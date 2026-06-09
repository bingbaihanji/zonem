# PBR IBL 黑边修复 & MSAA UI 简化 设计

日期: 2026-06-09

## 问题描述

1. **PBR + HDR 天空盒黑边**：加载 HDR 环境贴图后开启 PBR 渲染，模型边缘出现粗黑白边，模型看起来偏二维扁平。关闭天空盒后黑边仍存在。
2. **MSAA UI**：移除 ComboBox 中的"关闭"选项，仅保留 2x/4x/8x。

## 根因分析

PBR shader（`pbr.frag`）中直接光照路径有 kD floor 防护，但 IBL 路径缺失：

```glsl
// 直接光照（第159-160行）— 有保护
vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
kD = max(kD, vec3(0.15)); // prevent black silhouette against skybox

// IBL 路径（第168-169行）— 缺少保护
vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
// 无 floor，grazing angle 时 kD → 0
```

grazing angle（模型边缘，`NdotV → 0`）时 Fresnel `F → 1`，导致 `kD → 0`，IBL 漫反射消失，仅剩镜面反射，产生黑白边缘伪影。

次要问题：AO 被同时乘到漫反射和镜面反射上（物理不正确）。

## 修改方案

### 1. PBR Shader（`pbr.frag`）

**a) 添加 kD floor（第169行后）：**

```glsl
vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
kD = max(kD, vec3(0.15)); // 新增
```

**b) AO 仅影响漫反射（第176行）：**

```glsl
// 改前
ambient = (kD * diffuse + specular) * mat_ao;
// 改后
ambient = kD * diffuse * mat_ao + specular;
```

### 2. MSAA UI（`MainMenuBar.kt`）

- ComboBox items: `["关闭", "2x", "4x", "8x"]` → `["2x", "4x", "8x"]`
- 索引映射简化：`0→2, 1→4, 2→8`，移除 `else→0`
- 默认选中 4x（索引 1）

## 影响范围

| 文件 | 改动 |
|---|---|
| `src/main/resources/shaders/pbr.frag` | +1 行，修改 1 行 |
| `src/main/kotlin/.../ui/menu/MainMenuBar.kt` | ~5 行修改 |

无新增文件，无 API 变更，无需测试更新。
