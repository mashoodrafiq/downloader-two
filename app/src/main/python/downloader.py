import glob, json, os
import yt_dlp

cancelled = set()
BASE = {"quiet": True, "no_warnings": True, "noplaylist": True}

def get_info(url):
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

def download(url, selector, out_dir, task_id, callback):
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
