#!/usr/bin/env python3
"""Real-network InnerTube stream diagnostic (GitHub Actions only).

Replicates Euristic's player clients exactly (same context fields, headers
and personas as InnerTube.kt), resolves a song found via WEB_REMIX search,
then probes the chosen audio URL the way ExoPlayer would: start, middle and
tail Range requests, with both the app user-agent and the client persona
user-agent. Prints status/format/probe facts only -- never stream URLs,
cookies or tokens.
"""
import json
import re
import sys
import time
import urllib.request
import urllib.error

API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
APP_UA = "Euristic/1.0.0 (Android; +https://github.com/XbibzOfficial777/Euristic)"
WEB_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
          "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")

CLIENTS = [
    ("VISIONOS", "1.02", "101",
     "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
     "(KHTML, like Gecko) Version/26.0 Safari/605.1.15",
     {"deviceModel": "RealityDevice17,1", "osName": "visionOS",
      "osVersion": "26.5.23O471"}),
    ("IOS_PRODUCER", "0.147.945", "92",
     "com.google.ios.youtube.producer/0.147.945 (iPhone16,2; U; CPU iOS 18_5 like Mac OS X)",
     {"deviceModel": "iPhone16,2", "osName": "iOS", "osVersion": "18.5"}),
    ("ANDROID_VR", "1.65.10", "28",
     "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; Quest 3) gzip",
     {"androidSdkVersion": 32, "deviceModel": "Quest 3", "osName": "Android", "osVersion": "12L"}),
    ("WEB_REMIX", "1.20250101.01.00", "67", WEB_UA, {}),
    ("ANDROID_MUSIC", "8.39.42", "21",
     "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 14) gzip",
     {"androidSdkVersion": 34, "osName": "Android", "osVersion": "14"}),
    ("IOS", "21.26.4", "5",
     "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_5 like Mac OS X)",
     {"deviceModel": "iPhone16,2", "osName": "iOS", "osVersion": "18.5"}),
    ("ANDROID", "21.26.364", "3",
     "com.google.android.youtube/21.26.364 (Linux; U; Android 14) gzip",
     {"androidSdkVersion": 34, "osName": "Android", "osVersion": "14"}),
]


VISITOR = {"data": None}


def bootstrap_visitor():
    """Server-issued visitorData from the music page, like the app harvests."""
    try:
        req = urllib.request.Request("https://music.youtube.com/",
                                     headers={"User-Agent": WEB_UA})
        with urllib.request.urlopen(req, timeout=30) as resp:
            html = resp.read().decode("utf-8", "replace")
        m = re.search(r'"VISITOR_DATA"\s*:\s*"([^"]+)"', html)
        if m:
            VISITOR["data"] = m.group(1)
    except Exception as e:  # noqa: BLE001
        print(f"visitor bootstrap failed: {type(e).__name__}")
    print(f"visitorData={'present' if VISITOR['data'] else 'absent'}")
    return VISITOR["data"]


def post(host, endpoint, body, client_name, client_version, client_id, ua):
    url = f"https://{host}/youtubei/v1/{endpoint}?key={API_KEY}&prettyPrint=false"
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode(),
        headers={
            "Content-Type": "application/json",
            "User-Agent": ua,
            "X-Goog-Api-Format-Version": "1",
            "X-YouTube-Client-Name": client_id,
            "X-YouTube-Client-Version": client_version,
        },
        method="POST",
    )
    if VISITOR["data"]:
        req.add_header("X-Goog-Visitor-Id", VISITOR["data"])
    if host == "music.youtube.com":
        req.add_header("Origin", "https://music.youtube.com")
        req.add_header("Referer", "https://music.youtube.com/")
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8", "replace"))


def context(name, version, extra=None):
    client = {"clientName": name, "clientVersion": version, "hl": "id", "gl": "ID"}
    if extra:
        client.update(extra)
    if VISITOR["data"]:
        client["visitorData"] = VISITOR["data"]
    return {"context": {"client": client}}


def find_video_id(query):
    body = context("WEB_REMIX", "1.20250101.01.00")
    body["query"] = query
    data = post("music.youtube.com", "search", body, "WEB_REMIX",
                "1.20250101.01.00", "67", WEB_UA)
    found = []

    def walk(node):
        if isinstance(node, dict):
            vid = node.get("videoId")
            if isinstance(vid, str) and len(vid) == 11:
                found.append(vid)
            for value in node.values():
                walk(value)
        elif isinstance(node, list):
            for value in node:
                walk(value)

    walk(data)
    return found[0] if found else None


def probe(url, ua, start, end):
    req = urllib.request.Request(url, headers={
        "User-Agent": ua,
        "Range": f"bytes={start}-{end}",
    })
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = resp.read()
            return (f"HTTP {resp.status} bytes={len(data)} "
                    f"type={resp.headers.get('Content-Type', '')} "
                    f"range={resp.headers.get('Content-Range', '-')} "
                    f"{int((time.time() - t0) * 1000)}ms")
    except urllib.error.HTTPError as e:
        return f"HTTP {e.code} {int((time.time() - t0) * 1000)}ms"
    except Exception as e:  # noqa: BLE001 - diagnostic summary only
        return f"ERROR {type(e).__name__}: {e}"


def main():
    query = sys.argv[1] if len(sys.argv) > 1 else "Negoro Angin Silvy Kumalasari"
    bootstrap_visitor()
    video_id = find_video_id(query)
    print(f"search query={query!r} videoId={video_id}")
    if not video_id:
        print("RESULT: search returned no videoId")
        return 1
    any_playable = False
    for name, version, cid, ua, extra in CLIENTS:
        print(f"\n== {name} {version} ==")
        body = context(name, version, extra)
        body.update({"videoId": video_id, "racyCheckOk": True, "contentCheckOk": True})
        try:
            data = post("www.youtube.com", "player", body, name, version, cid, ua)
        except Exception as e:  # noqa: BLE001
            print(f"player request failed: {type(e).__name__}: {e}")
            continue
        status = (data.get("playabilityStatus") or {}).get("status", "?")
        reason = (data.get("playabilityStatus") or {}).get("reason", "")
        details = data.get("videoDetails") or {}
        streaming = data.get("streamingData") or {}
        adaptive = streaming.get("adaptiveFormats") or []
        progressive = streaming.get("formats") or []
        direct_audio = [f for f in adaptive
                        if str(f.get("mimeType", "")).startswith("audio/") and f.get("url")]
        cipher_audio = [f for f in adaptive
                        if str(f.get("mimeType", "")).startswith("audio/")
                        and not f.get("url")]
        print(f"playability={status} reason={reason!r} "
              f"lengthSeconds={details.get('lengthSeconds')} "
              f"adaptive={len(adaptive)} progressive={len(progressive)} "
              f"directAudio={len(direct_audio)} cipherAudio={len(cipher_audio)} "
              f"dash={'yes' if streaming.get('dashManifestUrl') else 'no'} "
              f"hls={'yes' if streaming.get('hlsManifestUrl') else 'no'}")
        # Video ladder facts (no URLs): real source resolutions the
        # manual menu must list for this song/episode.
        direct_video = [f for f in adaptive
                        if str(f.get("mimeType", "")).startswith("video/")
                        and f.get("url")]
        ladder = sorted({(f.get("height") or 0, f.get("qualityLabel") or "")
                         for f in direct_video if f.get("height")})
        print(f"directVideo={len(direct_video)} ladder={ladder} "
              f"muxedHeights={sorted({f.get('height') for f in progressive if f.get('url') and f.get('height')})}")
        if direct_video:
            top = max(direct_video, key=lambda f: f.get("height") or 0)
            print(f"  videoProbe top {top.get('qualityLabel')} "
                  f"itag={top.get('itag')}: {probe(top['url'], ua, 0, 65535)}")
        muxed = [f for f in progressive if f.get("url")]
        if status != "OK" or (not direct_audio and not muxed):
            continue
        chosen = sorted(direct_audio, key=lambda f: f.get("bitrate", 0))[-1] \
            if direct_audio else muxed[0]
        length = int(chosen.get("contentLength") or 0)
        print(f"chosen itag={chosen.get('itag')} mime={chosen.get('mimeType')} "
              f"bitrate={chosen.get('bitrate')} contentLength={length} "
              f"approxDurationMs={chosen.get('approxDurationMs')}")
        url = chosen["url"]
        ranges = [("start", 0, 65535)]
        if length > 200_000:
            ranges.append(("middle", length // 2, length // 2 + 65535))
            ranges.append(("tail", length - 65536, length - 1))
        for label, start, end in ranges:
            print(f"  probe[{label}] appUA:    {probe(url, APP_UA, start, end)}")
            print(f"  probe[{label}] clientUA: {probe(url, ua, start, end)}")
        any_playable = True
    if not any_playable:
        # Hypothesis matrix for the bot wall: fresh visitors (VISIONOS
        # rejects ~1 in 4 visitor IDs), no visitor at all, US locale.
        print("\n== bot-wall hypothesis matrix (VISIONOS) ==")
        name, version, cid, ua, extra = CLIENTS[0]
        for label, visitor in [("fresh-visitor-1", "new"), ("fresh-visitor-2", "new"),
                               ("no-visitor", None)]:
            if visitor == "new":
                bootstrap_visitor()
            else:
                VISITOR["data"] = None
            body = context(name, version, extra)
            body.update({"videoId": video_id, "racyCheckOk": True,
                         "contentCheckOk": True})
            try:
                data = post("www.youtube.com", "player", body, name, version, cid, ua)
                st = (data.get("playabilityStatus") or {}).get("status", "?")
                ad = (data.get("streamingData") or {}).get("adaptiveFormats") or []
                direct = [f for f in ad if f.get("url")
                          and str(f.get("mimeType", "")).startswith("audio/")]
                print(f"{label}: playability={st} directAudio={len(direct)}")
                if st == "OK" and direct:
                    any_playable = True
            except Exception as e:  # noqa: BLE001
                print(f"{label}: failed {type(e).__name__}")
    print(f"\nRESULT: {'at least one client resolved direct audio' if any_playable else 'NO client resolved direct audio'}")
    return 0 if any_playable else 2


if __name__ == "__main__":
    sys.exit(main())
