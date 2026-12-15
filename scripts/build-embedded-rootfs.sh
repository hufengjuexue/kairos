#!/usr/bin/env bash
# 构建 Kairos 内置离线共享 Ubuntu 24.04 arm64 Agent 底座压缩包：
# 预装 python3 / pip / pyyaml / ripgrep / jq / sqlite3 / git / curl / ca-certificates / tzdata / bash / diffutils
# 输出至 app/src/main/assets/workspace/rootfs-arm64.tar.xz
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
OUT_DIR="${REPO_ROOT}/app/src/main/assets/workspace"
OUT_FILE="${1:-${OUT_DIR}/rootfs-arm64.tar.xz}"

UBUNTU_BASE_URL="${UBUNTU_BASE_URL:-https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz}"
WORK_DIR="$(mktemp -d)"
cleanup() {
    if mountpoint -q "${WORK_DIR}/rootfs/proc" 2>/dev/null; then sudo umount "${WORK_DIR}/rootfs/proc" || true; fi
    if mountpoint -q "${WORK_DIR}/rootfs/sys" 2>/dev/null; then sudo umount "${WORK_DIR}/rootfs/sys" || true; fi
    if mountpoint -q "${WORK_DIR}/rootfs/dev/pts" 2>/dev/null; then sudo umount "${WORK_DIR}/rootfs/dev/pts" || true; fi
    if mountpoint -q "${WORK_DIR}/rootfs/dev" 2>/dev/null; then sudo umount "${WORK_DIR}/rootfs/dev" || true; fi
    sudo rm -rf "${WORK_DIR}" || rm -rf "${WORK_DIR}"
}
trap cleanup EXIT

mkdir -p "${OUT_DIR}" "${WORK_DIR}/rootfs"

if [ -f "${OUT_FILE}" ] && [ "${FORCE_REBUILD:-0}" != "1" ]; then
    echo "Embedded rootfs already exists at ${OUT_FILE} ($(du -h "${OUT_FILE}" | cut -f1)). Set FORCE_REBUILD=1 to rebuild."
    exit 0
fi

echo "==> Downloading Ubuntu 24.04 arm64 base: ${UBUNTU_BASE_URL}"
curl -fL --retry 3 --retry-delay 3 -o "${WORK_DIR}/ubuntu-base.tar.gz" "${UBUNTU_BASE_URL}"

echo "==> Extracting base rootfs..."
sudo tar -xzf "${WORK_DIR}/ubuntu-base.tar.gz" -C "${WORK_DIR}/rootfs"

# 在 x86_64 宿主机上支持两种 arm64 chroot 模式：
# 1. 内核 binfmt_misc 已注册带 F (fix-binary) 标志的 qemu-aarch64（如 docker/setup-qemu-action 或 Ubuntu 26.04 qemu-user-binfmt），无需拷贝二进制
# 2. 否则回退拷贝 qemu-aarch64-static 进 rootfs
HOST_ARCH="$(uname -m)"
QEMU_BIN=""
if [ "${HOST_ARCH}" != "aarch64" ] && [ "${HOST_ARCH}" != "arm64" ]; then
    BINFMT_FIXED=0
    for f in /proc/sys/fs/binfmt_misc/qemu-aarch64*; do
        if [ -r "$f" ] && grep -q '^enabled' "$f" && grep -q '^flags:.*F' "$f"; then
            BINFMT_FIXED=1
            echo "==> Detected fixed-binary binfmt handler: $f"
            break
        fi
    done
    if [ "${BINFMT_FIXED}" != "1" ]; then
        QEMU_BIN="$(command -v qemu-aarch64-static || true)"
        if [ -z "${QEMU_BIN}" ]; then
            echo "ERROR: Neither fixed-binary qemu-aarch64 binfmt nor qemu-aarch64-static found on ${HOST_ARCH}." >&2
            exit 1
        fi
        sudo cp "${QEMU_BIN}" "${WORK_DIR}/rootfs/usr/bin/qemu-aarch64-static"
    fi
fi

echo "==> Preparing chroot DNS & mounts..."
sudo cp /etc/resolv.conf "${WORK_DIR}/rootfs/etc/resolv.conf"
sudo mount -t proc /proc "${WORK_DIR}/rootfs/proc"
sudo mount --bind /dev "${WORK_DIR}/rootfs/dev"

echo "==> Installing pre-bundled Kairos Agent toolchain inside Ubuntu 24.04 arm64..."
sudo chroot "${WORK_DIR}/rootfs" /bin/bash -euxo pipefail -c '
export DEBIAN_FRONTEND=noninteractive
export LANG=C.UTF-8
export LC_ALL=C.UTF-8

apt-get update
apt-get install -y --no-install-recommends \
    bash \
    ca-certificates \
    coreutils \
    curl \
    diffutils \
    git \
    jq \
    python3 \
    python3-pip \
    python3-yaml \
    ripgrep \
    sqlite3 \
    tzdata

# 创建 python -> python3 软链并解除 Ubuntu 24.04 PEP 668 的 pip 安装限制
ln -sf /usr/bin/python3 /usr/local/bin/python
cat > /etc/pip.conf << 'PIPCONF'
[global]
break-system-packages = true
disable-pip-version-check = true
PIPCONF

# 验证核心二进制全部可用
python --version
python3 --version
rg --version | head -n 1
jq --version
sqlite3 --version
git --version
curl --version | head -n 1

# 清理缓存与冗余文档，最大化压缩率
apt-get autoremove -y --purge
apt-get clean
rm -rf \
    /var/lib/apt/lists/* \
    /var/cache/apt/archives/* \
    /tmp/* \
    /var/tmp/* \
    /usr/share/doc/* \
    /usr/share/man/* \
    /usr/share/info/* \
    /usr/share/lintian/* \
    /usr/share/linda/* \
    /root/.cache
'

echo "==> Unmounting chroot..."
sudo umount "${WORK_DIR}/rootfs/dev"
sudo umount "${WORK_DIR}/rootfs/proc"
if [ -n "${QEMU_BIN}" ]; then
    sudo rm -f "${WORK_DIR}/rootfs/usr/bin/qemu-aarch64-static"
fi

echo "==> Packing ${OUT_FILE} (xz -6 -T0)..."
sudo tar --numeric-owner -C "${WORK_DIR}/rootfs" -cf - . | xz -6 -T0 > "${OUT_FILE}.tmp"
mv -f "${OUT_FILE}.tmp" "${OUT_FILE}"
echo "==> Done! Output: ${OUT_FILE} ($(du -h "${OUT_FILE}" | cut -f1))"
