package com.bingbaihanji.fxgl3d.api.structure;

import java.nio.ByteBuffer;

/** 截图原始像素（RGBA8），由 gui 负责编码保存。 */
public record ImageData(int width, int height, ByteBuffer rgba) {
}
