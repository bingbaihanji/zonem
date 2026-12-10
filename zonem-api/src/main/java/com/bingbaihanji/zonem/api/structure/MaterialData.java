package com.bingbaihanji.zonem.api.structure;

import org.jspecify.annotations.Nullable;

/** 单个子网格的材质快照；renderer 按路径自行加载/缓存纹理。 */
public final class MaterialData {
    private String materialName = "";
    private @Nullable String diffuseTexturePath;
    private @Nullable String normalTexturePath;
    private @Nullable String metallicRoughnessTexturePath;
    private @Nullable String aoTexturePath;
    private @Nullable String emissiveTexturePath;
    private @Nullable String specularTexturePath;
    private @Nullable String opacityTexturePath;
    private @Nullable String roughnessTexturePath;
    private @Nullable String metallicTexturePath;

    private float opacity = 1f;
    private float shininess = 32f;
    private float normalBumpMultiplier = 1f;
    private boolean hasSpecularSourceMaterial;

    private Rgba specularColor = Rgba.WHITE;
    private Rgba emissiveFactor = Rgba.BLACK;
    private float metallic;
    private float roughness = 0.5f;
    private float ao = 1f;

    /** glTF alpha 模式：0=OPAQUE，1=MASK，2=BLEND。 */
    private int alphaMode = 0;
    /** MASK 模式的 alpha 裁剪阈值，默认 0.5。 */
    private float alphaCutoff = 0.5f;

    public String getMaterialName() { return materialName; }
    public void setMaterialName(String materialName) { this.materialName = materialName; }

    public @Nullable String getDiffuseTexturePath() { return diffuseTexturePath; }
    public void setDiffuseTexturePath(@Nullable String diffuseTexturePath) {
        this.diffuseTexturePath = diffuseTexturePath;
    }

    public @Nullable String getNormalTexturePath() { return normalTexturePath; }
    public void setNormalTexturePath(@Nullable String normalTexturePath) {
        this.normalTexturePath = normalTexturePath;
    }

    public @Nullable String getMetallicRoughnessTexturePath() { return metallicRoughnessTexturePath; }
    public void setMetallicRoughnessTexturePath(@Nullable String metallicRoughnessTexturePath) {
        this.metallicRoughnessTexturePath = metallicRoughnessTexturePath;
    }

    public @Nullable String getAoTexturePath() { return aoTexturePath; }
    public void setAoTexturePath(@Nullable String aoTexturePath) { this.aoTexturePath = aoTexturePath; }

    public @Nullable String getEmissiveTexturePath() { return emissiveTexturePath; }
    public void setEmissiveTexturePath(@Nullable String emissiveTexturePath) {
        this.emissiveTexturePath = emissiveTexturePath;
    }

    public @Nullable String getSpecularTexturePath() { return specularTexturePath; }
    public void setSpecularTexturePath(@Nullable String specularTexturePath) {
        this.specularTexturePath = specularTexturePath;
    }

    public @Nullable String getOpacityTexturePath() { return opacityTexturePath; }
    public void setOpacityTexturePath(@Nullable String opacityTexturePath) {
        this.opacityTexturePath = opacityTexturePath;
    }

    public @Nullable String getRoughnessTexturePath() { return roughnessTexturePath; }
    public void setRoughnessTexturePath(@Nullable String roughnessTexturePath) {
        this.roughnessTexturePath = roughnessTexturePath;
    }

    public @Nullable String getMetallicTexturePath() { return metallicTexturePath; }
    public void setMetallicTexturePath(@Nullable String metallicTexturePath) {
        this.metallicTexturePath = metallicTexturePath;
    }

    public float getOpacity() { return opacity; }
    public void setOpacity(float opacity) { this.opacity = opacity; }

    public float getShininess() { return shininess; }
    public void setShininess(float shininess) { this.shininess = shininess; }

    public float getNormalBumpMultiplier() { return normalBumpMultiplier; }
    public void setNormalBumpMultiplier(float normalBumpMultiplier) {
        this.normalBumpMultiplier = normalBumpMultiplier;
    }

    public boolean getHasSpecularSourceMaterial() { return hasSpecularSourceMaterial; }
    public void setHasSpecularSourceMaterial(boolean hasSpecularSourceMaterial) {
        this.hasSpecularSourceMaterial = hasSpecularSourceMaterial;
    }

    public Rgba getSpecularColor() { return specularColor; }
    public void setSpecularColor(Rgba specularColor) { this.specularColor = specularColor; }

    public Rgba getEmissiveFactor() { return emissiveFactor; }
    public void setEmissiveFactor(Rgba emissiveFactor) { this.emissiveFactor = emissiveFactor; }

    public float getMetallic() { return metallic; }
    public void setMetallic(float metallic) { this.metallic = metallic; }

    public float getRoughness() { return roughness; }
    public void setRoughness(float roughness) { this.roughness = roughness; }

    public float getAo() { return ao; }
    public void setAo(float ao) { this.ao = ao; }

    public int getAlphaMode() { return alphaMode; }
    public void setAlphaMode(int alphaMode) { this.alphaMode = alphaMode; }

    public float getAlphaCutoff() { return alphaCutoff; }
    public void setAlphaCutoff(float alphaCutoff) { this.alphaCutoff = alphaCutoff; }
}
