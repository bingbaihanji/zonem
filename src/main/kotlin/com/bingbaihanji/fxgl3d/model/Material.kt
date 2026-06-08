package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

/** 材质数据，包含颜色、纹理和 PBR 参数 */
data class Material(
    val name: String = "default",
    val diffuseColor: Vector3f = Vector3f(0.8f, 0.8f, 0.8f),
    val ambientColor: Vector3f = Vector3f(0.2f, 0.2f, 0.2f),
    val specularColor: Vector3f = Vector3f(1f, 1f, 1f),
    val shininess: Float = 32f,
    val diffuseTexturePath: String? = null,
    val metallic: Float = 0.0f,
    val roughness: Float = 0.5f,
    val ao: Float = 1.0f,
    val metallicRoughnessTexturePath: String? = null,
    val normalTexturePath: String? = null,
    val aoTexturePath: String? = null,
    val emissiveTexturePath: String? = null,
    val emissiveFactor: Vector3f = Vector3f(1f, 1f, 1f),
)
