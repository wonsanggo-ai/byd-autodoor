import datetime
import json
import sys

# args: versionCode versionName apkUrl sha256 size notesFile outFile
code, name, url, sha, size, notes_file, out_file = sys.argv[1:8]
notes = open(notes_file, encoding="utf-8").read()
data = {
    "versionCode": int(code),
    "versionName": name,
    "apkUrl": url,
    "sha256": sha,
    "size": int(size),
    "notes": notes,
    "publishedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
}
open(out_file, "w", encoding="utf-8", newline="\n").write(json.dumps(data, ensure_ascii=False, indent=2))
