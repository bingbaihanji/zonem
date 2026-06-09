# PBR + HDR 天空盒：模型阴影区域纯黑

日期: 2026-06-09

## 现象

开启 PBR 渲染模式，加载 HDR 天空盒文件后，模型背光面（阴影区域）出现纯黑，边缘有粗黑白边，模型整体偏二维扁平感。关闭天空盒后问题依然存在。默认程序化天空盒和关闭 PBR 时无此问题。

## 根因

PBR shader（`pbr.frag`）IBL 路径存在三个问题：

### 1. 缺少 kD floor（第 169 行）

直接光照路径有 `kD = max(kD, vec3(0.15))` 防止 grazing angle 时漫反射分量归零，但 IBL 路径漏掉了这行。

grazing angle（模型边缘，`NdotV → 0`）时 Fresnel `F → 1`，`kD = (1-F)*(1-m) → 0`，IBL 漫反射完全消失，只剩镜面反射产生黑白边缘伪影。

### 2. AO 错误乘到镜面反射（第 176 行）

`ambient = (kD * diffuse + specular) * mat_ao` 将 AO 同时应用于漫反射和镜面反射。AO 应仅影响漫反射。

### 3. IBL 辐照度暗区无兜底（第 177 行）

HDR 全景图的地面等暗区经辐照度卷积后，特定法线方向（如朝下）的 `irradiance` 值接近零，导致漫反射 IBL 几乎无贡献。非 IBL 路径有恒定的 `ambientColor * ambientIntensity` 兜底，但 IBL 路径缺少等效机制。

## 解决方法

`pbr.frag` 第 167-179 行，IBL 路径改为：

```glsl
vec3 F = fresnelSchlickRoughness(max(dot(N, V), 0.0), F0, mat_roughness);
vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
kD = max(kD, vec3(0.15));                          // 修复1: 与直接光照保持一致
vec3 irradiance = texture(irradianceMap, N).rgb * 1.2;
vec3 diffuse = irradiance * albedo;
float MAX_REFLECTION_LOD = 4.0;
vec3 prefilteredColor = textureLod(prefilterMap, R, mat_roughness * MAX_REFLECTION_LOD).rgb;
vec2 envBRDF = texture(brdfLUT, vec2(max(dot(N, V), 0.0), mat_roughness)).rg;
vec3 specular = prefilteredColor * (F * envBRDF.x + envBRDF.y);
vec3 iblAmbient = kD * diffuse * mat_ao + specular;   // 修复2: AO 仅影响漫反射
vec3 fallbackAmbient = ambientColor * ambientIntensity * albedo * mat_ao;
ambient = max(iblAmbient, fallbackAmbient);            // 修复3: 不低于非IBL环境光
```

三处改动：
1. 第 170 行：`kD = max(kD, vec3(0.15))`
2. 第 177 行：`ambient = kD * diffuse * mat_ao + specular`（AO 仅乘漫反射）
3. 第 179 行：`ambient = max(iblAmbient, fallbackAmbient)`（IBL 不低于非 IBL）
