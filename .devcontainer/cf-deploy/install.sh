#!/bin/sh
set -e

# Homebrew
if ! type brew >/dev/null 2>&1; then
    NONINTERACTIVE=1 su vscode -s /bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"

    echo >> /home/vscode/.bashrc
    echo 'eval "$(/home/linuxbrew/.linuxbrew/bin/brew shellenv)"' >> /home/vscode/.bashrc
    eval "$(/home/linuxbrew/.linuxbrew/bin/brew shellenv)"
fi

su vscode -s /bin/bash -c "brew install cloudfoundry/tap/cf-cli@8"
su vscode -s /bin/bash -c "cf install-plugin -f multiapps"

MBT_VERSION=1.2.53
case "$(uname -m)" in
    x86_64) MBT_ARCH=amd64; MBT_SHA256=4c1a4ed738c4962d488dfad5d7188f8f49059b5dfb64559462a397810f4c67ed ;;
    aarch64|arm64) MBT_ARCH=arm64; MBT_SHA256=392c35d2debc46c412364a2ce254d66cbe557d4dd6c002c753743fbe477bdb92 ;;
    *) echo "Unsupported architecture $(uname -m)" >&2; exit 1 ;;
esac
MBT_TMP="$(mktemp -d)"
curl -fsSLo "$MBT_TMP/mbt.tar.gz" "https://github.com/SAP/cloud-mta-build-tool/releases/download/v${MBT_VERSION}/cloud-mta-build-tool_${MBT_VERSION}_Linux_${MBT_ARCH}.tar.gz"
echo "${MBT_SHA256}  $MBT_TMP/mbt.tar.gz" | sha256sum -c -
tar -xzf "$MBT_TMP/mbt.tar.gz" -C /usr/local/bin mbt
rm -rf "$MBT_TMP"
