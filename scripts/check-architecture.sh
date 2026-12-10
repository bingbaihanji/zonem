#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
fail=0

check() {
    local module="$1"
    local description="$2"
    local pattern="$3"
    local dir="$ROOT/$module/src/main"

    if [ ! -d "$dir" ]; then
        return 0
    fi

    local hits
    hits="$(grep -RInE "$pattern" "$dir" 2>/dev/null || true)"
    if [ -n "$hits" ]; then
        echo "ARCHITECTURE VIOLATION [$module] $description" >&2
        echo "$hits" >&2
        fail=1
    fi
}

check zonem-foundation "不得依赖 UI/图形/原生桥" \
    'import javafx|import org\.lwjgl|import com\.huskerdev'
check zonem-algorithm "不得依赖 UI/图形/原生桥" \
    'import javafx|import org\.lwjgl|import com\.huskerdev'
check zonem-api "纯 Java 契约不得依赖 UI/图形/Gson" \
    'import javafx|import org\.lwjgl|import com\.huskerdev|import com\.google\.gson'
check zonem-draw-opengl "不得反向依赖 core/analysis/gui 或 JavaFX" \
    'import javafx|import com\.bingbaihanji\.zonem\.(core|analysis|gui|controller|view\.ui)|import com\.bingbaihanji\.zonem\.util\.Config'
check zonem-core "不得依赖 JavaFX/LWJGL/draw/analysis/gui/Config/AWT" \
    'import javafx|import org\.lwjgl|import com\.bingbaihanji\.zonem\.(draw|analysis|gui|controller|view\.renderer)|import com\.bingbaihanji\.zonem\.util\.Config|import java\.awt|import javax\.imageio'
check zonem-analysis "不得依赖 core/gui/algorithm/OpenGL/JavaFX" \
    'import javafx|import org\.lwjgl\.opengl|import com\.bingbaihanji\.zonem\.(core|gui|algorithm|method)'
check zonem-gui "不得依赖 draw/analysis/controller 或旧 view 包" \
    'import com\.bingbaihanji\.zonem\.(draw\.opengl|analysis|controller|view\.renderer|view\.ui)|import org\.lwjgl|import com\.bingbaihanji\.zonem\.util\.Config'

if [ "$fail" -ne 0 ]; then
    echo "Architecture check FAILED" >&2
    exit 1
fi

echo "Architecture check OK"
