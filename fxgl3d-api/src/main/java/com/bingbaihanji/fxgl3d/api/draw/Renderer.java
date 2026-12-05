package com.bingbaihanji.fxgl3d.api.draw;

import com.bingbaihanji.fxgl3d.api.structure.*;

/** 渲染后端契约。core 只依赖本接口，不出现 LWJGL/GL 类型。 */
public interface Renderer {
    void init();

    void resize(int width, int height);

    /** 按帧快照执行渲染；渲染线程调用。 */
    void render(RenderFrame frame);

    void dispose();

    MeshHandle createMesh(RenderMeshData data);

    MeshHandle createLodMesh(RenderMeshData data, MeshHandle base);

    void destroyMesh(MeshHandle handle);

    /** CPU 蒙皮后更新顶点缓冲；渲染线程调用。 */
    void updateSkinnedMesh(MeshHandle handle, java.nio.FloatBuffer vertexData);

    void loadEnvironmentMap(String path);

    EnvironmentStatus getEnvironmentStatus();

    void reloadShaders();

    void requestPick(int x, int y);

    /** 返回 pickId；-1 表示无结果。 */
    int pollPickId();

    ImageData readPixels();

    RenderStats getStats();

    GpuTaskQueue getGpuTasks();
}
