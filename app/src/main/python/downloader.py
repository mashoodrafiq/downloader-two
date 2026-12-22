import glob, json, os
import yt_dlp
from java import jarray, jbyte, jclass

cancelled = set()
BASE = {"quiet": True, "no_warnings": True, "noplaylist": True}
AGENT = ("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
         "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36")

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
    opts = dict(BASE, format=selector, progress_hooks=[hook],
                outtmpl=os.path.join(out_dir, "%(format_id)s.%(ext)s"))
    with yt_dlp.YoutubeDL(opts) as y:
        y.download([url])
    return json.dumps(glob.glob(os.path.join(out_dir, "*")))

def cancel(task_id):
    cancelled.add(task_id)
