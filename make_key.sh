#!/data/data/com.termux/files/usr/bin/bash
# Makes a NEW private signing key, stores it ONLY in GitHub Secrets and removes the old key from the repo.
set -e
cd "$(dirname "$0")"
command -v keytool >/dev/null || pkg install -y openjdk-17
command -v gh >/dev/null || pkg install -y gh
REPO=$(git remote get-url origin | sed -E 's#^.*github.com[:/]##; s#\.git$##')
echo "Repo: $REPO"
if ! gh auth status >/dev/null 2>&1; then
  echo "Paste your GitHub token (classic token with 'repo' access) and press Enter:"
  read -r -s TOKEN
  echo "$TOKEN" | gh auth login --with-token
fi
OUT="$HOME/airhockey-release.jks"
if [ -f "$OUT" ]; then echo "$OUT already exists. Move it away first."; exit 1; fi
PASS=$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)
keytool -genkeypair -keystore "$OUT" -storetype PKCS12 -alias airhockey -keyalg RSA -keysize 2048 -validity 36500 \
  -storepass "$PASS" -keypass "$PASS" -dname "CN=AirHockey, O=AirHockey, C=IR"
base64 -w0 "$OUT" | gh secret set KEYSTORE_B64 --repo "$REPO"
printf '%s' "$PASS" | gh secret set KS_PASS --repo "$REPO"
git rm -q --cached keystore/airhockey.jks 2>/dev/null || true
rm -f keystore/airhockey.jks
echo
echo "================ SAVE THESE IN A SAFE PLACE ================"
echo "Key file : $OUT"
echo "Password : $PASS"
echo "If you lose them you can never update the app on Bazaar."
echo "============================================================"
echo "Now run: git add -A && git commit -m 'new signing key' && git push"
