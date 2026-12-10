package com.bingbaihanji.zonem.model

import org.joml.Vector3f

/** 材质数据，包含颜色、纹理和 PBR 参数 */
data class
Material(
    val name: String = "default",

    // ---- 经典 Phong 颜色参数 ----
    val diffuseColor: Vector3f = Vector3f(0.8f, 0.8f, 0.8f),
    val ambientColor: Vector3f = Vector3f(0.2f, 0.2f, 0.2f),
    val specularColor: Vector3f = Vector3f(1f, 1f, 1f),
    val shininess: Float = 32f,

    // ---- 透明度 ----
    val opacity: Float = 1.0f,                            // MTL: d
    val illumModel: Int = 2,                              // MTL: illum

    // ---- PBR 标量 ----
    var metallic: Float = 0.0f,
    var roughness: Float = 0.5f,
    var ao: Float = 1.0f,

    // ---- 贴图路径（经典） ----
    val diffuseTexturePath: String? = null,               // map_Kd
    val specularTexturePath: String? = null,              // map_Ks
    val shininessTexturePath: String? = null,             // map_Ns
    val emissiveTexturePath: String? = null,              // map_Ke
    val opacityTexturePath: String? = null,               // map_d
    val normalTexturePath: String? = null,                // map_Bump / bump / norm / map_Kn
    val normalBumpMultiplier: Float = 1.0f,               // -bm

    // ---- 贴图路径（PBR） ----
    val metallicRoughnessTexturePath: String? = null,     // glTF 风格打包贴图
    val roughnessTexturePath: String? = null,             // map_Pr
    val metallicTexturePath: String? = null,              // map_Pm
    val aoTexturePath: String? = null,                    // map_Ao
    val displacementTexturePath: String? = null,          // disp（仅记录）

    val emissiveFactor: Vector3f = Vector3f(0f, 0f, 0f),

    // ---- glTF alpha 模式（旧 MTL/OBJ 资产保持默认 OPAQUE） ----
    val alphaMode: Int = 0,                               // 0=OPAQUE, 1=MASK, 2=BLEND
    val alphaCutoff: Float = 0.5f,                        // MASK 裁剪阈值
)
