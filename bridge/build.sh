#!/bin/bash
# Builds the AirPlay bridge (AirConnect's airupnp) for Android arm64.
# Output: ../app/src/main/jniLibs/arm64-v8a/libairupnp.so (a program; the lib*.so name
# is what makes Android unpack it somewhere it may be executed).
#
# Usage: ./build.sh [work-dir]     needs the NDK, git, perl and make
set -euo pipefail

AIRCONNECT_COMMIT=b24bc9da526f48fa1a7a60e6b3af3b97fe34d0a5   # 1.12.8
API=31
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=${1:-$HERE/build}
NDK=${ANDROID_NDK_ROOT:-$(ls -d "$HOME"/Library/Android/sdk/ndk/* | sort -V | tail -1)}
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
CC=$BIN/aarch64-linux-android$API-clang
JOBS=$(getconf _NPROCESSORS_ONLN)
mkdir -p "$WORK"; WORK=$(cd "$WORK" && pwd)
SRC=$WORK/src

if [ ! -d "$SRC" ]; then
	git init -q "$SRC"
	git -C "$SRC" remote add origin https://github.com/philippe44/AirConnect
	git -C "$SRC" fetch -q --depth 1 origin $AIRCONNECT_COMMIT
	git -C "$SRC" checkout -q FETCH_HEAD
	git -C "$SRC" submodule -q update --init --depth 1 \
		common/dmap-parser common/libpupnp common/libopenssl common/libmdns common/libcodecs common/crosstools common/libraop
	git -C "$SRC/common/libopenssl" submodule -q update --init --depth 1 openssl
	git -C "$SRC/common/libpupnp" submodule -q update --init --depth 1 pupnp
	git -C "$SRC" apply "$HERE/android.patch"
	git -C "$SRC/common/libraop" apply "$HERE/libraop.patch"
fi
C=$SRC/common

# libcrypto only: AirPlay needs RSA and AES, nothing else.
SSL=$WORK/openssl
if [ ! -f "$SSL/libcrypto.a" ]; then
	mkdir -p "$SSL"; cd "$SSL"
	export ANDROID_NDK_HOME=$NDK ANDROID_NDK_ROOT=$NDK PATH=$BIN:$PATH
	perl "$C/libopenssl/openssl/Configure" android-arm64 -D__ANDROID_API__=$API \
		no-shared no-tests no-engine no-dso no-ui-console >configure.log
	make -j"$JOBS" build_generated >make.log 2>&1
	make -j"$JOBS" libcrypto.a >>make.log 2>&1
fi

OBJ=$WORK/obj; rm -rf "$OBJ"; mkdir -p "$OBJ"
P=$C/libpupnp/pupnp
FLAGS=(-O2 -fPIE -D_GNU_SOURCE -DNDEBUG -DUPNP_STATIC_LIB -DHAVE_STRNLEN=1 -DHAVE_STRNDUP=1 -DSSL_STATIC_LIB -DOPENSSL_SUPPRESS_DEPRECATED
	-D_FORTIFY_SOURCE=2 -fstack-protector-strong -ffunction-sections -fdata-sections -w
	-I"$HERE" -I"$SSL/include" -I"$C/libopenssl/openssl/include"
	-I"$C" -I"$C/crosstools/src" -I"$C/dmap-parser" -I"$C/libraop/src" -I"$C/libcodecs/addons"
	-I"$C/libmdns/mdnssvc" -I"$C/libmdns/mdnssd" -I"$C/libpupnp/addons" -I"$SRC/airupnp/src/inc"
	-I"$C/libpupnp/targets/linux/aarch64/include/upnp"
	-I"$P/ixml/inc" -I"$P/ixml/src/inc" -I"$P/upnp/inc" -I"$P/upnp/src/inc"
	-I"$P/upnp/src/threadutil" -I"$P/upnp/src/ssdp")

FILES=("$HERE/encoder_wav.c"
	"$SRC"/airupnp/src/{avt_util,airupnp,mr_util,config_upnp}.c
	"$C"/crosstools/src/{cross_util,cross_log,cross_net,cross_thread,cross_ssl,platform}.c
	"$C"/libraop/src/{raop_server,raop_streamer,alac}.c
	"$C/dmap-parser/dmap_parser.c"
	"$C"/libmdns/mdnssvc/{mdns,mdnsd}.c "$C/libmdns/mdnssd/mdnssd.c"
	"$C/libpupnp/addons/ixmlextra.c"
	"$P"/ixml/src/*.c
	$(find "$P/upnp/src" -name '*.c' ! -name inet_pton.c ! -name win_dll.c))

i=0; pids=()
for f in "${FILES[@]}"; do
	i=$((i + 1))
	"$CC" "${FLAGS[@]}" -c "$f" -o "$OBJ/$i-$(basename "$f" .c).o" & pids+=($!)
	[ $((i % JOBS)) -ne 0 ] || { for p in "${pids[@]}"; do wait "$p"; done; pids=(); }
done
for p in ${pids[@]+"${pids[@]}"}; do wait "$p"; done

OUT=$HERE/../app/src/main/jniLibs/arm64-v8a/libairupnp.so
mkdir -p "$(dirname "$OUT")"
"$CC" -pie -s -Wl,--gc-sections -Wl,-z,max-page-size=16384 "$OBJ"/*.o "$SSL/libcrypto.a" -lm -ldl -o "$OUT"
ls -l "$OUT"
