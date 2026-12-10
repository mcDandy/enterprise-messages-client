#!/bin/bash
set -e

SERVER_IP="${1:-192.168.1.115}"
SERVER_PORT="${2:-8443}"
SERVER_REPO_PATH="${3:-../enterprise-messages-server}"

echo "=== Step 1: Running server's certificate creation script ==="
SERVER_CERT_SCRIPT="$SERVER_REPO_PATH/scripts/create-dev-certificate.sh"
if [ -f "$SERVER_REPO_PATH/certs/certificate.pem" ]; then
    echo "Using existing server certificate."
elif [ -f "$SERVER_CERT_SCRIPT" ]; then
    echo "Executing $SERVER_CERT_SCRIPT with IP $SERVER_IP..."
    bash "$SERVER_CERT_SCRIPT" "$SERVER_IP"
else
    echo "Warning: Server certificate script not found at $SERVER_CERT_SCRIPT."
fi

echo "=== Step 2: Copying certificate to app/src/debug/res/raw/devserver.crt ==="
RAW_DIR="app/src/debug/res/raw"
mkdir -p "$RAW_DIR"
CERT_DEST="$RAW_DIR/devserver.crt"
SERVER_CERT_PATH="$SERVER_REPO_PATH/certs/certificate.pem"

if [ -f "$SERVER_CERT_PATH" ]; then
    cp "$SERVER_CERT_PATH" "$CERT_DEST"
    echo "Copied server certificate to $CERT_DEST"
else
    echo "Error: Server certificate not found at $SERVER_CERT_PATH after running creation script."
    exit 1
fi

mkdir -p app/src/debug/res/xml
cp scripts/development-network-security-config.xml app/src/debug/res/xml/network_security_config.xml
# Remove a public certificate exported by older versions of this script.
rm -f app/src/main/res/raw/devserver.crt

echo "=== Step 3: Setting server IP (${SERVER_IP}) and port (${SERVER_PORT}) in strings.xml ==="
STRINGS_PATH="app/src/main/res/values/strings.xml"
if [[ "$OSTYPE" == "darwin"* ]]; then
    sed -i '' "s|<string name=\"server_ip\">.*</string>|<string name=\"server_ip\">${SERVER_IP}</string>|" "$STRINGS_PATH"
    sed -i '' "s|<integer name=\"server_port\">.*</integer>|<integer name=\"server_port\">${SERVER_PORT}</integer>|" "$STRINGS_PATH"
else
    sed -i "s|<string name=\"server_ip\">.*</string>|<string name=\"server_ip\">${SERVER_IP}</string>|" "$STRINGS_PATH"
    sed -i "s|<integer name=\"server_port\">.*</integer>|<integer name=\"server_port\">${SERVER_PORT}</integer>|" "$STRINGS_PATH"
fi
echo "Updated server_ip to ${SERVER_IP} and server_port to ${SERVER_PORT} in $STRINGS_PATH"

echo "=== Step 4: Building APK via Gradle (assembleDebug) ==="
./gradlew assembleDebug

echo "=== Build Successful! APK located at app/build/outputs/apk/debug/app-debug.apk ==="
