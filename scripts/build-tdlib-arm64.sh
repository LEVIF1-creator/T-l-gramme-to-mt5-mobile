#!/usr/bin/env bash
# Source rebuild fallback for expired CI artifact; pinned official dependencies.
set -euo pipefail
: "${RUNNER_TEMP:?}" "${GITHUB_WORKSPACE:?}" "${ANDROID_HOME:?}"
export CMAKE_BUILD_PARALLEL_LEVEL=2
TDLIB_SHA=61f2c63ee8aa0020f00d1d937b3eefb47a466767
NDK_VERSION=27.2.12479018
OPENSSL_TAG=openssl-3.5.10
mkdir -p "$RUNNER_TEMP/tdlib-source"
git -C "$RUNNER_TEMP/tdlib-source" init
git -C "$RUNNER_TEMP/tdlib-source" remote add origin https://github.com/tdlib/td.git
git -C "$RUNNER_TEMP/tdlib-source" fetch --depth 1 origin "$TDLIB_SHA"
git -C "$RUNNER_TEMP/tdlib-source" checkout --detach FETCH_HEAD
test "$(git -C "$RUNNER_TEMP/tdlib-source" rev-parse HEAD)" = "$TDLIB_SHA"
cd "$RUNNER_TEMP/tdlib-source/example/android"
# Limit upstream OpenSSL script to the intended Samsung architecture.
sed -i 's/for ABI in arm64-v8a armeabi-v7a x86_64 x86 ; do/for ABI in arm64-v8a ; do/' build-openssl.sh
grep -F 'for ABI in arm64-v8a ; do' build-openssl.sh
sed -i 's/-DANDROID_PLATFORM="android-\$ANDROID_API_LEVEL"/-DANDROID_PLATFORM="android-\$ANDROID_API_LEVEL" -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON/' build-tdlib.sh
./build-openssl.sh "$ANDROID_HOME" "$NDK_VERSION" "$RUNNER_TEMP/openssl-android" "$OPENSSL_TAG"
./build-tdlib.sh "$ANDROID_HOME" "$NDK_VERSION" "$RUNNER_TEMP/openssl-android" c++_static JSONJava 33 arm64-v8a
test -s tdlib/libs/arm64-v8a/libtdjsonjava.so
test -s tdlib/java/org/drinkless/tdlib/JsonClient.java
mkdir -p "$GITHUB_WORKSPACE/app/src/main/java/org/drinkless/tdlib" "$GITHUB_WORKSPACE/app/src/main/jniLibs/arm64-v8a" "$GITHUB_WORKSPACE/app/src/main/assets/licenses"
cp tdlib/java/org/drinkless/tdlib/JsonClient.java "$GITHUB_WORKSPACE/app/src/main/java/org/drinkless/tdlib/"
cp tdlib/libs/arm64-v8a/libtdjsonjava.so "$GITHUB_WORKSPACE/app/src/main/jniLibs/arm64-v8a/"
cp "$RUNNER_TEMP/tdlib-source/LICENSE_1_0.txt" "$GITHUB_WORKSPACE/app/src/main/assets/licenses/TDLib.txt"
# Preserve upstream OpenSSL license via the pinned official repository.
git clone --depth 1 --branch "$OPENSSL_TAG" https://github.com/openssl/openssl.git "$RUNNER_TEMP/openssl-license"
cp "$RUNNER_TEMP/openssl-license/LICENSE.txt" "$GITHUB_WORKSPACE/app/src/main/assets/licenses/OpenSSL.txt"
