#!/bin/sh
# Signs emptiness.apk for others. Android takes an update only from the key that the app on the phone came with, so there
# is one key for that, which is kept: ~/.android/emptiness.jks, with its password in the keychain of macOS. The first
# apps were signed with the debug key of the computer that built them. They take the update too, because the lineage says
# that this key has taken the place of that one.
set -eu

key=${EMPTINESS_KEY:-$HOME/.android/emptiness}
[ -n "${KEY_PASSWORD:-}" ] || KEY_PASSWORD=$(security find-generic-password -s "Emptiness for Android" -w)
export KEY_PASSWORD
signer=$(find "$ANDROID_HOME/build-tools" -name apksigner | sort -V | tail -1)
cd "$(dirname "$0")"
"$signer" sign --lineage "$key.lineage" --rotation-min-sdk-version 30 \
    --ks "$HOME/.android/debug.keystore" --ks-pass pass:android \
    --next-signer --ks "$key.jks" --ks-pass env:KEY_PASSWORD emptiness.apk
"$signer" verify --print-certs emptiness.apk | grep SHA-256
