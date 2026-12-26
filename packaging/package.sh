#!/usr/bin/env bash
set -euo pipefail

# Build separate Client and Server native packages for Linux (.deb / .rpm) or macOS (.dmg).
# Usage: bash packaging/package.sh [deb|rpm|dmg|all]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${ROOT_DIR}"

TARGET="${1:-all}"
APP_VERSION="$(python3 -c '
import xml.etree.ElementTree as ET
tree = ET.parse("pom.xml")
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
print(tree.getroot().findtext("m:version", namespaces=ns).strip())
')"
VENDOR="accelerator-s"
MODULES="java.base,java.desktop,java.logging,java.naming,java.prefs,java.sql,java.xml,jdk.charsets,jdk.crypto.ec"
OS_NAME="$(uname -s)"
ARCH_RAW="$(uname -m)"

case "${ARCH_RAW}" in
  x86_64|amd64)
    DEB_ARCH="amd64"
    RPM_ARCH="x86_64"
    MAC_ARCH="x64"
    ;;
  aarch64|arm64)
    DEB_ARCH="arm64"
    RPM_ARCH="aarch64"
    MAC_ARCH="arm64"
    ;;
  *)
    DEB_ARCH="${ARCH_RAW}"
    RPM_ARCH="${ARCH_RAW}"
    MAC_ARCH="${ARCH_RAW}"
    ;;
esac

echo "=== Building Maven project (version ${APP_VERSION}) ==="
mvn -q -DskipTests package

BUILD_DIR="${ROOT_DIR}/build"
DIST_DIR="${BUILD_DIR}/dist"
INPUT_CLIENT="${BUILD_DIR}/input-client"
INPUT_SERVER="${BUILD_DIR}/input-server"
TMP_OUT="${BUILD_DIR}/jpackage-tmp"

rm -rf "${INPUT_CLIENT}" "${INPUT_SERVER}" "${TMP_OUT}"
mkdir -p "${INPUT_CLIENT}" "${INPUT_SERVER}" "${DIST_DIR}" "${TMP_OUT}"

cp target/ftp_file_transfer.jar "${INPUT_CLIENT}/"
cp lib/*.jar "${INPUT_CLIENT}/"

cp target/ftp_file_transfer-server.jar "${INPUT_SERVER}/"
cp lib/*.jar "${INPUT_SERVER}/"

build_one() {
  local role="$1"       # client | server
  local pkg_type="$2"   # deb | rpm | dmg
  local input_dir main_jar main_class pkg_name display_name desc icon_path out_file

  if [[ "${role}" == "client" ]]; then
    input_dir="${INPUT_CLIENT}"
    main_jar="ftp_file_transfer.jar"
    main_class="FTP.Client.ClientGUI"
    pkg_name="ftp-file-transfer-client"
    display_name="FTP文件传输助手 客户端"
    desc="用于浏览、上传和下载文件的 FTP/FTPS 客户端"
    if [[ "${pkg_type}" == "dmg" ]]; then
      icon_path="${ROOT_DIR}/packaging/icons/client.icns"
    else
      icon_path="${ROOT_DIR}/packaging/icons/client.png"
    fi
  else
    input_dir="${INPUT_SERVER}"
    main_jar="ftp_file_transfer-server.jar"
    main_class="FTP.Server.FtpServer"
    pkg_name="ftp-file-transfer-server"
    display_name="FTP文件传输助手 服务端"
    desc="支持权限控制与 FTPS 加密的 FTP 服务端"
    if [[ "${pkg_type}" == "dmg" ]]; then
      icon_path="${ROOT_DIR}/packaging/icons/server.icns"
    else
      icon_path="${ROOT_DIR}/packaging/icons/server.png"
    fi
  fi

  local work_out="${TMP_OUT}/${role}-${pkg_type}"
  local res_dir="${TMP_OUT}/res-${role}-${pkg_type}"
  rm -rf "${work_out}" "${res_dir}"
  mkdir -p "${work_out}" "${res_dir}"

  local args=(
    --type "${pkg_type}"
    --app-version "${APP_VERSION}"
    --vendor "${VENDOR}"
    --description "${desc}"
    --input "${input_dir}"
    --main-jar "${main_jar}"
    --main-class "${main_class}"
    --icon "${icon_path}"
    --java-options "-Dftp.packaged=true"
    --add-modules "${MODULES}"
    --dest "${work_out}"
  )

  if [[ "${pkg_type}" == "deb" || "${pkg_type}" == "rpm" ]]; then
    cat > "${res_dir}/${pkg_name}.desktop" <<EOF
[Desktop Entry]
Name=${display_name}
Name[zh_CN]=${display_name}
Comment=${desc}
Exec=APPLICATION_LAUNCHER
Icon=APPLICATION_ICON
Terminal=false
Type=Application
Categories=Network;
MimeType=
EOF
    args+=(
      --name "${pkg_name}"
      --linux-package-name "${pkg_name}"
      --linux-menu-group "Network"
      --linux-shortcut
      --resource-dir "${res_dir}"
    )
  fi

  if [[ "${pkg_type}" == "deb" ]]; then
    args+=(
      --linux-deb-maintainer "2256882969@qq.com"
      --linux-app-category "net"
      --linux-package-deps "python3, python3-dbus, python3-gi, gir1.2-glib-2.0"
    )
    out_file="${DIST_DIR}/${pkg_name}-${APP_VERSION}-linux-${DEB_ARCH}.deb"
  elif [[ "${pkg_type}" == "rpm" ]]; then
    args+=(
      --linux-app-category "Applications/Internet"
    )
    out_file="${DIST_DIR}/${pkg_name}-${APP_VERSION}-linux-${RPM_ARCH}.rpm"
  elif [[ "${pkg_type}" == "dmg" ]]; then
    local bundle_id="io.github.accelerator-s.${pkg_name}"
    args+=(
      --name "${display_name}"
      --mac-package-identifier "${bundle_id}"
      --mac-package-name "${display_name}"
    )
    out_file="${DIST_DIR}/${pkg_name}-${APP_VERSION}-macos-${MAC_ARCH}.dmg"
  else
    echo "Unsupported package type: ${pkg_type}" >&2
    exit 1
  fi

  echo "=== Packaging ${role} (${pkg_type}) ==="
  jpackage "${args[@]}"

  local produced
  produced="$(find "${work_out}" -maxdepth 1 -type f -name "*.${pkg_type}" | head -n 1)"
  if [[ -z "${produced}" ]]; then
    echo "Failed to find generated .${pkg_type} in ${work_out}" >&2
    exit 1
  fi
  mv -f "${produced}" "${out_file}"
  echo "-> ${out_file}"
}

if [[ "${OS_NAME}" == "Linux" ]]; then
  if [[ "${TARGET}" == "all" || "${TARGET}" == "deb" ]]; then
    build_one client deb
    build_one server deb
  fi
  if [[ "${TARGET}" == "rpm" ]]; then
    build_one client rpm
    build_one server rpm
  elif [[ "${TARGET}" == "all" ]]; then
    if command -v rpmbuild >/dev/null 2>&1; then
      build_one client rpm
      build_one server rpm
    else
      echo "Note: rpmbuild not found, skipping .rpm build."
    fi
  fi
elif [[ "${OS_NAME}" == "Darwin" ]]; then
  if [[ "${TARGET}" == "all" || "${TARGET}" == "dmg" ]]; then
    build_one client dmg
    build_one server dmg
  else
    echo "Unsupported target on macOS: ${TARGET}" >&2
    exit 1
  fi
else
  echo "Unsupported OS for package.sh: ${OS_NAME}. Use packaging/package-windows.ps1 on Windows." >&2
  exit 1
fi

echo "=== Done! Artifacts in ${DIST_DIR} ==="
ls -lh "${DIST_DIR}"
