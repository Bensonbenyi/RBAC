#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .runtime
umask 077
if [ ! -f .runtime/private.pem ]; then
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out .runtime/private.pem
  openssl pkey -in .runtime/private.pem -pubout -out .runtime/public.pem
else
  echo 'Existing signing key retained'
fi
if [ ! -f .runtime/aes.key ]; then
  openssl rand 32 | base64 > .runtime/aes.key
fi
if [ ! -f .runtime/hmac.key ]; then
  openssl rand 32 | base64 > .runtime/hmac.key
fi
