import glob, html, json, os, re
import yt_dlp
from java import jarray, jbyte, jclass

cancelled = set()
BASE = {"quiet": True, "no_warnings": True, "noplaylist": True}
AGENT = ("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
         "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36")

def is_snapchat(url):
    return "snapchat.com" in url.lower()

def open_url(url):
    conn = jclass("java.net.URL")(url).openConnection()
    conn.setRequestProperty("User-Agent", AGENT)
    conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
    conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
    conn.setConnectTimeout(20000)
    conn.setReadTimeout(30000)
    code = conn.getResponseCode()
    if code != 200:
        raise Exception("Snapchat returned error %d" % code)
    return conn

def chunks(conn):
    stream = conn.getInputStream()
    buf = jarray(jbyte)(65536)
    try:
        while True:
            n = stream.read(buf)
            if n < 0:
                break
            yield bytes(buf)[:n]
    finally:
        stream.close()

def find_video(node):
    if isinstance(node, dict):
        if node.get("@type") == "VideoObject" and node.get("contentUrl"):
            return node
        node = list(node.values())
    if isinstance(node, list):
        for child in node:
            found = find_video(child)
            if found:
                return found
    return None

def snapchat_video(url):
    page = b"".join(chunks(open_url(url))).decode("utf-8", "replace")
    pattern = r'<script[^>]*application/ld\+json[^>]*>(.*?)</script>'
    for block in re.findall(pattern, page, re.S):
        try:
            video = find_video(json.loads(block))
        except ValueError:
            continue
        if video:
            return video["contentUrl"]
    meta = re.search(r'<meta[^>]*property="og:video(?::secure_url|:url)?"[^>]*content="([^"]+)"', page)
    if meta:
        return html.unescape(meta.group(1))
    raise Exception("No public Snapchat video found on this page")

def get_info(url):
    if is_snapchat(url):
        snapchat_video(url)
        name = url.split("?")[0].rstrip("/").split("/")[-1][-12:]
        return json.dumps({"title": "Snapchat_" + name,
                           "options": [{"label": "Best available", "selector": "snapchat"}]})
    with yt_dlp.YoutubeDL(BASE) as y:
        info = y.extract_info(url, download=False)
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
    done = 0
    with open(os.path.join(out_dir, "snapchat.mp4"), "wb") as out:
        for chunk in chunks(conn):
            if task_id in cancelled:
                raise Exception("Cancelled")
            out.write(chunk)
            done += len(chunk)
            if total > 0:
                callback.onProgress(int(done * 100 / total))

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
    opts = dict(BASE, format=selector, progress_hooks=[hook],
                outtmpl=os.path.join(out_dir, "%(format_id)s.%(ext)s"))
    with yt_dlp.YoutubeDL(opts) as y:
        y.download([url])
    return json.dumps(glob.glob(os.path.join(out_dir, "*")))

def cancel(task_id):
    cancelled.add(task_id)
