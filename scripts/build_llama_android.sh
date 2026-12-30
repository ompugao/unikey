#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LLAMA_DIR="${ROOT_DIR}/.third_party/llama.cpp"
LLAMA_REPO="https://github.com/azooKey/llama.cpp.git"
LLAMA_BRANCH="${LLAMA_BRANCH:-feat/zenz-hc4-gguf}"
ANDROID_NDK="${ANDROID_NDK:-/opt/android-sdk/ndk/29.0.14206865}"
ABIS=("arm64-v8a" "x86_64")

if [[ ! -d "${ANDROID_NDK}" ]]; then
  echo "ERROR: ANDROID_NDK not found at ${ANDROID_NDK}" >&2
  exit 1
fi

if [[ ! -d "${LLAMA_DIR}/.git" ]]; then
  mkdir -p "$(dirname "${LLAMA_DIR}")"
  git clone --depth 1 --branch "${LLAMA_BRANCH}" "${LLAMA_REPO}" "${LLAMA_DIR}"
fi

# Copy public headers needed by zenz_bridge.cpp
INCLUDE_DST="${ROOT_DIR}/zenz/src/main/cpp/include"
rm -rf "${INCLUDE_DST}"
mkdir -p "${INCLUDE_DST}"
cp "${LLAMA_DIR}/include/"*.h "${INCLUDE_DST}/"
cp "${LLAMA_DIR}/ggml/include/"*.h "${INCLUDE_DST}/"

for ABI in "${ABIS[@]}"; do
  echo "=== Building azooKey/llama.cpp for ${ABI} ==="
  BUILD_DIR="${LLAMA_DIR}/build-android-${ABI}"
  EXTRA_FLAGS=()
  if [[ "${ABI}" == "arm64-v8a" ]]; then
    # Target baseline ARMv8.2-A with dotprod/fp16 disabled for broad real-device compatibility
    EXTRA_FLAGS+=("-DCMAKE_C_FLAGS=-march=armv8-a" "-DCMAKE_CXX_FLAGS=-march=armv8-a")
  fi

  cmake -G Ninja -S "${LLAMA_DIR}" -B "${BUILD_DIR}" \
    -DCMAKE_TOOLCHAIN_FILE="${ANDROID_NDK}/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="${ABI}" \
    -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release \
    -DBUILD_SHARED_LIBS=ON \
    -DLLAMA_BUILD_TESTS=OFF \
    -DLLAMA_BUILD_EXAMPLES=OFF \
    -DLLAMA_BUILD_SERVER=OFF \
    -DLLAMA_BUILD_COMMON=OFF \
    -DLLAMA_BUILD_TOOLS=OFF \
    -DLLAMA_CURL=OFF \
    -DGGML_OPENMP=OFF \
    -DGGML_LLAMAFILE=OFF \
    -DGGML_CCACHE=OFF \
    -DGGML_VULKAN=OFF \
    -DGGML_NATIVE=OFF \
    -DGGML_CPU_ARM_ARCH=armv8-a \
    "${EXTRA_FLAGS[@]}"

  cmake --build "${BUILD_DIR}" --target llama -j"$(nproc)"

  JNI_DST="${ROOT_DIR}/zenz/src/main/jniLibs/${ABI}"
  rm -rf "${JNI_DST}"
  mkdir -p "${JNI_DST}"

  find "${BUILD_DIR}/bin" -maxdepth 2 -name "lib*.so" -exec cp -L {} "${JNI_DST}/" \;
  echo "Copied .so libraries for ${ABI}:"
  ls -lh "${JNI_DST}/"
done

echo "=== Done building azooKey/llama.cpp for all ABIs ==="
