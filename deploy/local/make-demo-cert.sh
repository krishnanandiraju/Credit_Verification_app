#!/bin/sh
# Makes a throwaway signing key and certificate for the PAN demo in deploy/local/demo/ (git-ignored).
# The provider simulator treats this certificate as the one registered with Protean.
set -eu
dir="$(dirname "$0")/demo"
mkdir -p "$dir"
openssl req -x509 -newkey rsa:2048 -nodes -keyout "$dir/signing-key.pem" -out "$dir/signing-certificate.pem" \
  -days 90 -subj "/CN=Demo Bank (synthetic)" 2>/dev/null
# The simulator container runs as another user and needs only the certificate.
chmod 644 "$dir/signing-certificate.pem"
echo "Upload $dir/signing-certificate.pem and $dir/signing-key.pem on the setup screen."
