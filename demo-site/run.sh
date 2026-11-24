#!/usr/bin/env sh
# Starts the Harbour Town demo website on http://127.0.0.1:8081/  (Ctrl+C to stop)
cd "$(dirname "$0")" || exit 1
exec python3 server.py "$@"
