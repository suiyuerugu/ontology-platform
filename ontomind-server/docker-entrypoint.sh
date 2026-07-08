#!/bin/sh
set -e

# Fix volume permissions - Docker volumes are root-owned by default
# This runs as root before dropping to ontomind user
if [ -d "/app/tdb2" ]; then
    chown -R ontomind:ontomind /app/tdb2
fi
if [ -d "/app/logs" ]; then
    chown -R ontomind:ontomind /app/logs
fi
if [ -d "/app/tmp" ]; then
    chown -R ontomind:ontomind /app/tmp
fi

# Drop to ontomind user and execute the real command
exec su-exec ontomind java $JAVA_OPTS -jar app.jar
