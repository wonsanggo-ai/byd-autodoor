#!/usr/bin/env bash
# BYD AutoDoor OTA publish script.
# Usage:
#   ./publish.sh                          # 버전 자동 올림(+빌드) 후 GitHub 릴리스 배포
#   ./publish.sh --notes "변경 요약"       # 릴리스 노트 지정
#   ./publish.sh --no-bump --notes "..."  # 버전 유지, 같은 버전 재배포(기존 릴리스 교체)
set -euo pipefail
cd "$(dirname "$0")"

REPO="wonsanggo-ai/byd-autodoor"
GRADLE="app/build.gradle.kts"
NOTES=""
BUMP=1
while [[ $# -gt 0 ]]; do
  case "$1" in
    --notes) NOTES="$2"; shift 2;;
    --notes-file) NOTES="$(cat "$2")"; shift 2;;
    --no-bump) BUMP=0; shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

if ! TOKEN="$(gh auth token -u wonsanggo-ai 2>/dev/null)" || [[ -z "$TOKEN" ]]; then
  echo "ERROR: gh 계정 wonsanggo-ai 로그인이 필요합니다." >&2
  exit 1
fi
export GH_TOKEN="$TOKEN"

CUR_CODE=$(grep -oE 'versionCode[[:space:]]*=[[:space:]]*[0-9]+' "$GRADLE" | grep -oE '[0-9]+' | head -1)
CUR_NAME=$(grep -oE 'versionName[[:space:]]*=[[:space:]]*"[^"]+"' "$GRADLE" | sed -E 's/.*"([^"]+)"/\1/' | head -1)

if [[ "$BUMP" == "1" ]]; then
  NEW_CODE=$((CUR_CODE + 1))
  NEW_NAME=$(python - "$CUR_NAME" <<'PY'
import sys
v = sys.argv[1].split('.')
while len(v) < 3:
    v.append('0')
v[2] = str(int(v[2]) + 1)
print('.'.join(v))
PY
)
  python - "$GRADLE" "$NEW_CODE" "$NEW_NAME" <<'PY'
import re, sys
p, code, name = sys.argv[1], sys.argv[2], sys.argv[3]
s = open(p, encoding='utf-8').read()
s = re.sub(r'versionCode\s*=\s*\d+', f'versionCode = {code}', s, count=1)
s = re.sub(r'versionName\s*=\s*"[^"]+"', f'versionName = "{name}"', s, count=1)
open(p, 'w', encoding='utf-8', newline='\n').write(s)
PY
else
  NEW_CODE="$CUR_CODE"
  NEW_NAME="$CUR_NAME"
fi

TAG="v$NEW_NAME"
NAME="BYD-AutoDoor-v$NEW_NAME.apk"
echo "== Publishing BYD AutoDoor $TAG (versionCode $NEW_CODE) =="

if [[ ! -f keystore.properties || ! -f keystore/byd-autodoor-release.jks ]]; then
  echo "ERROR: 릴리스 서명 키가 없습니다 (keystore.properties / keystore/byd-autodoor-release.jks)." >&2
  echo "       공개 저장소를 새로 클론한 경우라면 서명 키를 복구한 뒤 다시 실행하세요. 서명 키가 바뀌면 기존 앱 위에 덮어설치할 수 없습니다." >&2
  exit 1
fi

echo "== Building signed release APK (릴리스 키 서명, debuggable 아님) =="
cmd //c "gradlew.bat --no-daemon assembleRelease" > build-publish.log 2>&1 || {
  echo "BUILD FAILED — build-publish.log:" >&2
  grep -E "error:|FAILED|e: " build-publish.log | head -30 >&2 || tail -30 build-publish.log >&2
  exit 1
}
APK="app/build/outputs/apk/release/app-release.apk"
[[ -f "$APK" ]] || { echo "APK not found: $APK" >&2; exit 1; }
cp "$APK" "$NAME"

# 서명/보안 속성 검증
BUILD_TOOLS="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}/build-tools/34.0.0"
if [[ -x "$BUILD_TOOLS/apksigner.bat" || -f "$BUILD_TOOLS/apksigner.bat" ]]; then
  "$BUILD_TOOLS/apksigner.bat" verify "$NAME" || { echo "ERROR: APK 서명 검증 실패" >&2; exit 1; }
  CERT_DN="$("$BUILD_TOOLS/apksigner.bat" verify --print-certs "$NAME" 2>/dev/null | grep -m1 "Signer #1 certificate DN" || true)"
  echo "Signed: $CERT_DN"
  if ! "$BUILD_TOOLS/apksigner.bat" verify --print-certs "$NAME" 2>/dev/null | grep -q "CN=Android Debug"; then
    echo "Signing: release key (not Android Debug) OK"
  else
    echo "ERROR: APK가 Android Debug 키로 서명되었습니다 — 릴리스 키 설정을 확인하세요." >&2
    exit 1
  fi
  if [[ -f "$BUILD_TOOLS/aapt2.exe" ]]; then
    if "$BUILD_TOOLS/aapt2.exe" dump badging "$NAME" 2>/dev/null | grep -q "application-debuggable"; then
      echo "ERROR: APK에 application-debuggable 플래그가 있습니다." >&2
      exit 1
    fi
    echo "Security: debuggable flag absent OK"
  fi
fi

SHA=$(sha256sum "$NAME" | awk '{print $1}')
SIZE=$(stat -c %s "$NAME")
URL="https://github.com/$REPO/releases/download/$TAG/$NAME"
# 노트는 UTF-8 파일로 넘겨 Windows 콘솔 인코딩(cp949) 영향을 받지 않게 한다
printf '%s' "$NOTES" > build-notes.tmp
python make_update.py "$NEW_CODE" "$NEW_NAME" "$URL" "$SHA" "$SIZE" build-notes.tmp update.json
rm -f build-notes.tmp

echo "== Git commit & push =="
if [[ ! -d .git ]]; then
  git init -q -b main
fi
git config user.name "wonsanggo-ai"
git config user.email "wonsanggo-ai@users.noreply.github.com"
if ! git remote get-url origin >/dev/null 2>&1; then
  git remote add origin "https://github.com/$REPO.git"
fi
git add -A
if ! git diff --cached --quiet; then
  git commit -q -m "Release $TAG"
fi
git tag -f "$TAG" >/dev/null

if ! gh repo view "$REPO" >/dev/null 2>&1; then
  gh repo create "$REPO" --public --description "BYD Sealion 7 proximity auto door lock/unlock phone app (with OTA updates)" >/dev/null
fi

PUSH_URL="https://x-access-token:${TOKEN}@github.com/${REPO}.git"
git push -q "$PUSH_URL" HEAD:refs/heads/main
git push -q -f "$PUSH_URL" "refs/tags/$TAG"

echo "== GitHub Release =="
if [[ -z "$NOTES" ]]; then
  NOTES="BYD AutoDoor $TAG 자동 배포"
fi
if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
  gh release delete "$TAG" --repo "$REPO" --yes --cleanup-tag >/dev/null 2>&1 || true
  git push -q -f "$PUSH_URL" "refs/tags/$TAG" || true
fi
gh release create "$TAG" "$NAME" update.json \
  --repo "$REPO" --title "BYD AutoDoor $TAG" --notes "$NOTES" --latest

echo "== Done =="
echo "Release : https://github.com/$REPO/releases/tag/$TAG"
echo "Manifest: https://raw.githubusercontent.com/$REPO/main/update.json"
echo "APK     : $NAME  (sha256 $SHA)"
