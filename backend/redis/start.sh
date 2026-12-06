#!/bin/sh
set -eu

# Keep the credential out of redis-server arguments and generated config.
: "${REDIS_PASSWORD:?Set REDIS_PASSWORD}"
umask 077
config_dir=$(mktemp -d "${TMPDIR:-/tmp}/irisaegis-redis.XXXXXX")
password_hash=$(printf '%s' "$REDIS_PASSWORD" | sha256sum | cut -d ' ' -f 1)
printf '%s\n' \
    'bind 0.0.0.0' \
    'protected-mode yes' \
    'user default off' \
    "user attendance on #$password_hash ~* &* +@all -config -acl -module -debug -shutdown -replicaof -slaveof -flushall -flushdb" \
    > "$config_dir/redis.conf"
unset REDIS_PASSWORD password_hash
exec redis-server "$config_dir/redis.conf"
