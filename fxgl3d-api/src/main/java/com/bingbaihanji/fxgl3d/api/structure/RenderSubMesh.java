package com.bingbaihanji.fxgl3d.api.structure;

import com.bingbaihanji.fxgl3d.api.draw.MeshHandle;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** SceneObject 内单个 MeshEntry 的渲染快照，core 复用。 */
public final class RenderSubMesh {
    private @Nullable MeshHandle baseMesh;
    private List<MeshHandle> lodMeshes = List.of();
    private int selectedLodIndex;          // 0=base，1..n=lodMeshes[i-1]
    private PrimitiveTopology topology = PrimitiveTopology.TRIANGLES;
    private int vertexCount;
    private int indexCount;
    private int meshIndex;
    private int pickId;
    private final MaterialData material = new MaterialData();

    public @Nullable MeshHandle getBaseMesh() { return baseMesh; }
    public void setBaseMesh(@Nullable MeshHandle baseMesh) { this.baseMesh = baseMesh; }

    public List<MeshHandle> getLodMeshes() { return lodMeshes; }
    public void setLodMeshes(List<MeshHandle> lodMeshes) { this.lodMeshes = lodMeshes; }

    public int getSelectedLodIndex() { return selectedLodIndex; }
    public void setSelectedLodIndex(int selectedLodIndex) { this.selectedLodIndex = selectedLodIndex; }

    public PrimitiveTopology getTopology() { return topology; }
    public void setTopology(PrimitiveTopology topology) { this.topology = topology; }

    public int getVertexCount() { return vertexCount; }
    public void setVertexCount(int vertexCount) { this.vertexCount = vertexCount; }
    public int getIndexCount() { return indexCount; }
    public void setIndexCount(int indexCount) { this.indexCount = indexCount; }
    public int getMeshIndex() { return meshIndex; }
    public void setMeshIndex(int meshIndex) { this.meshIndex = meshIndex; }
    public int getPickId() { return pickId; }
    public void setPickId(int pickId) { this.pickId = pickId; }
    public MaterialData getMaterial() { return material; }

    /** Geometry/PBR 用：按 selectedLodIndex 选句柄；base-only pass 直接用 getBaseMesh()。 */
    public @Nullable MeshHandle getActiveMesh() {
        if (selectedLodIndex > 0 && selectedLodIndex <= lodMeshes.size()) {
            return lodMeshes.get(selectedLodIndex - 1);
        }
        return baseMesh;
    }
}
