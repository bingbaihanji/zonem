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

check fxgl3d-foundation "不得依赖 UI/图形/原生桥" \
    'import javafx|import org\.lwjgl|import com\.huskerdev'
check fxgl3d-algorithm "不得依赖 UI/图形/原生桥" \
    'import javafx|import org\.lwjgl|import com\.huskerdev'
check fxgl3d-api "纯 Java 契约不得依赖 UI/图形/Gson" \
    'import javafx|import org\.lwjgl|import com\.huskerdev|import com\.google\.gson'
check fxgl3d-draw-opengl "不得反向依赖 core/analysis/gui 或 JavaFX" \
    'import javafx|import com\.bingbaihanji\.fxgl3d\.(core|analysis|gui|controller|view\.ui)|import com\.bingbaihanji\.fxgl3d\.util\.Config'
check fxgl3d-core "不得依赖 JavaFX/LWJGL/draw/analysis/gui/Config/AWT" \
    'import javafx|import org\.lwjgl|import com\.bingbaihanji\.fxgl3d\.(draw|analysis|gui|controller|view\.renderer)|import com\.bingbaihanji\.fxgl3d\.util\.Config|import java\.awt|import javax\.imageio'
check fxgl3d-analysis "不得依赖 core/gui/algorithm/OpenGL/JavaFX" \
    'import javafx|import org\.lwjgl\.opengl|import com\.bingbaihanji\.fxgl3d\.(core|gui|algorithm|method)'
check fxgl3d-gui "不得依赖 draw/analysis/controller 或旧 view 包" \
    'import com\.bingbaihanji\.fxgl3d\.(draw\.opengl|analysis|controller|view\.renderer|view\.ui)|import org\.lwjgl|import com\.bingbaihanji\.fxgl3d\.util\.Config'

if [ "$fail" -ne 0 ]; then
    echo "Architecture check FAILED" >&2
    exit 1
fi

echo "Architecture check OK"
