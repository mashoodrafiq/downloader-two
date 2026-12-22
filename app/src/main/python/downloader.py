import glob, json, os, tempfile
from urllib.parse import urlparse
import yt_dlp
from java import jarray, jbyte, jclass

cancelled = set()
worked = {}
BASE = {"quiet": True, "no_warnings": True, "noplaylist": True}
AGENT = ("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
         "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36")

COOKIE_SITES = {
    "youtube": (["youtube.com", "youtu.be"], "https://www.youtube.com", ".youtube.com"),
    "instagram": (["instagram.com"], "https://www.instagram.com", ".instagram.com"),
    "facebook": (["facebook.com", "fb.watch"], "https://www.facebook.com", ".facebook.com"),
    "tiktok": (["tiktok.com"], "https://www.tiktok.com", ".tiktok.com"),
}

def site_of(url):
    host = (urlparse(url).hostname or "").lower()
    for name, (hosts, _, _) in COOKIE_SITES.items():
        if any(host == h or host.endswith("." + h) for h in hosts):
            return name
    return None

def cookie_file(site):
    _, page, domain = COOKIE_SITES[site]
    raw = jclass("android.webkit.CookieManager").getInstance().getCookie(page)
    if not raw:
        return None
    lines = ["# Netscape HTTP Cookie File"]
    for part in str(raw).split(";"):
        name, sep, value = part.strip().partition("=")
        if sep:
            lines.append("\t".join([domain, "TRUE", "/", "TRUE", "2147483647", name, value]))
    handle, path = tempfile.mkstemp(suffix=".txt")
    with os.fdopen(handle, "w") as f:
        f.write("\n".join(lines) + "\n")
    return path

def attempts(url):
    site = site_of(url)
    result = [("normal", None, False)]
    if site:
        result.append(("cookies", None, True))
    if site == "youtube":
        result.append(("mobile", ["android", "ios"], False))
        result.append(("web", ["web_safari", "mweb"], True))
        result.append(("tv", ["tv"], True))
    if url in worked:
        result.sort(key=lambda a: a[0] != worked[url])
    return result

def run(url, extra, action, task_id=None, out_dir=None):
    first_error = None
    for name, clients, use_cookies in attempts(url):
        opts = dict(BASE, **extra)
        path = None
        if use_cookies:
            path = cookie_file(site_of(url))
            if path:
                opts["cookiefile"] = path
            elif not clients:
                continue
        if clients:
            opts["extractor_args"] = {"youtube": {"player_client": clients}}
        before = set(glob.glob(os.path.join(out_dir, "*"))) if out_dir else set()
        try:
            with yt_dlp.YoutubeDL(opts) as y:
                result = action(y)
            worked[url] = name
            return result
        except Exception as e:
            if out_dir:
                for f in set(glob.glob(os.path.join(out_dir, "*"))) - before:
                    os.remove(f)
            if task_id is not None and task_id in cancelled:
                raise
            first_error = first_error or e
        finally:
            if path and os.path.exists(path):
                os.remove(path)
    raise first_error

def is_snapchat(url):
    return "snapchat.com" in url.lower()

def snapchat_video(url):
    app = jclass("com.chaquo.python.Python").getPlatform().getApplication()
    media = jclass("com.example.universaldownloader.SnapWeb").find(app, url)
    if not media:
        raise Exception("No video found on this Snapchat page")
    return media

def open_url(url):
    conn = jclass("java.net.URL")(url).openConnection()
    conn.setRequestProperty("User-Agent", AGENT)
    conn.setRequestProperty("Referer", "https://www.snapchat.com/")
    conn.setConnectTimeout(20000)
    conn.setReadTimeout(30000)
    code = conn.getResponseCode()
    if code != 200:
        raise Exception("Video server returned error %d" % code)
    return conn

def get_info(url):
    if is_snapchat(url):
        snapchat_video(url)
        name = url.split("?")[0].rstrip("/").split("/")[-1][-12:]
        return json.dumps({"title": "Snapchat_" + name,
                           "options": [{"label": "Best available", "selector": "snapchat"}]})
    info = run(url, {}, lambda y: y.extract_info(url, download=False))
    fm = info.get("formats") or []
    audio = [f for f in fm if f.get("vcodec") == "none" and f.get("ext") == "m4a"]
    options = {}
    for f in fm:
        h = f.get("height")
        if not h or f.get("vcodec") == "none":
            continue
        if f.get("acodec") != "none":
            options[h] = f["format_id"]
        elif audio and f.get("ext") == "mp4" and str(f.get("vcodec")).startswith("avc"):
            options[h] = f["format_id"] + "," + audio[-1]["format_id"]
    result = [{"label": "%dp" % h, "selector": options[h]} for h in sorted(options)]
    result.append({"label": "Best available", "selector": options[max(options)] if options else "best"})
    if audio:
        result.append({"label": "Audio only (M4A)", "selector": audio[-1]["format_id"]})
    return json.dumps({"title": info.get("title") or "download", "options": result})

def download_snapchat(url, out_dir, task_id, callback):
    conn = open_url(snapchat_video(url))
    total = conn.getContentLength()
    stream = conn.getInputStream()
    buf = jarray(jbyte)(65536)
    done = 0
    try:
        with open(os.path.join(out_dir, "snapchat.mp4"), "wb") as out:
            while True:
                if task_id in cancelled:
                    raise Exception("Cancelled")
                n = stream.read(buf)
                if n < 0:
                    break
                out.write(bytes(buf)[:n])
                done += n
                if total > 0:
                    callback.onProgress(int(done * 100 / total))
    finally:
        stream.close()

def download(url, selector, out_dir, task_id, callback):
    if is_snapchat(url):
        download_snapchat(url, out_dir, task_id, callback)
        return json.dumps(glob.glob(os.path.join(out_dir, "*")))
    def hook(d):
        if task_id in cancelled:
            raise Exception("Cancelled")
        total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
        if total:
            callback.onProgress(int(d.get("downloaded_bytes", 0) * 100 / total))
    extra = {"format": selector, "progress_hooks": [hook],
             "outtmpl": os.path.join(out_dir, "%(format_id)s.%(ext)s")}
    run(url, extra, lambda y: y.download([url]), task_id, out_dir)
    return json.dumps(glob.glob(os.path.join(out_dir, "*")))

def cancel(task_id):
    cancelled.add(task_id)
