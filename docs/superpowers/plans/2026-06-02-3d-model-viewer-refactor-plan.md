# 3D Model Viewer Refactor — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Refactor the existing GLB-only viewer into a multi-format 3D model viewer with arcball camera, multi-pass rendering, and MeshLab-lite feature set.

**Architecture:** Layered modular design — UI (JavaFX) → Scene → Renderer → Camera → Model → Loader, with Infrastructure (EventBus, Config, Disposable) shared across all layers. All new code in Kotlin under `src/main/kotlin/com/bingbaihanji/fxgl3d/`.

**Tech Stack:** Kotlin 2.3.0, Java 21, JavaFX 21, LWJGL 3.3.6, OpenGLFX-LWJGL 4.2.3, JOML 1.10.5, Maven

---

### Task 1: Setup — Create directory structure

**Files:**
- Create all package directories under `src/main/kotlin/com/bingbaihanji/fxgl3d/`
- Create `src/test/kotlin/com/bingbaihanji/fxgl3d/`
- Create `src/main/resources/shaders/`

- [ ] **Step 1: Create all package directories**

```bash
mkdir -p src/main/kotlin/com/bingbaihanji/fxgl3d/{ui/{menu,toolbar,panels,viewport},scene,renderer/pass,camera,model,loader,animation,graphics,util}
mkdir -p src/test/kotlin/com/bingbaihanji/fxgl3d/{loader,camera,model,util}
mkdir -p src/main/resources/shaders
mkdir -p src/test/resources/models
```

- [ ] **Step 2: Commit**

```bash
git add -A
git commit -m "chore: create directory structure for refactored modules"
```

---

### Task 2: Infrastructure — Disposable interface

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Disposable.kt`

- [ ] **Step 1: Write Disposable interface**

```kotlin
package com.bingbaihanji.fxgl3d.util

/**
 * GPU resource lifecycle marker.
 * AutoCloseable compatibility for use-with-resources.
 */
interface Disposable : AutoCloseable {
    fun dispose()
    override fun close() = dispose()
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Disposable.kt
git commit -m "feat: add Disposable interface for GPU resource lifecycle"
```

---

### Task 3: Infrastructure — EventBus

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/EventBus.kt`

- [ ] **Step 1: Write EventBus**

```kotlin
package com.bingbaihanji.fxgl3d.util

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass

object EventBus {
    private val subscribers = ConcurrentHashMap<KClass<*>, CopyOnWriteArrayList<(Any) -> Unit>>()

    inline fun <reified T : Any> subscribe(noinline handler: (T) -> Unit) {
        subscribers.getOrPut(T::class) { CopyOnWriteArrayList() }
            .add(handler as (Any) -> Unit)
    }

    inline fun <reified T : Any> unsubscribe(noinline handler: (T) -> Unit) {
        subscribers[T::class]?.remove(handler as (Any) -> Unit)
    }

    fun publish(event: Any) {
        subscribers[event::class]?.forEach { it(event) }
    }

    fun clear() = subscribers.clear()
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/EventBus.kt
git commit -m "feat: add EventBus for UI-Scene decoupling"
```

---

### Task 4: Infrastructure — MathUtils

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/MathUtils.kt`

- [ ] **Step 1: Write MathUtils extensions**

```kotlin
package com.bingbaihanji.fxgl3d.util

import org.joml.*

fun Matrix4f.toFloatArray(): FloatArray {
    val arr = FloatArray(16)
    this.get(arr)
    return arr
}

fun Matrix4f.toFloatBuffer(): java.nio.FloatBuffer {
    val buf = org.lwjgl.BufferUtils.createFloatBuffer(16)
    this.get(buf)
    return buf
}

fun Matrix4f.multiply(rhs: Matrix4f, dest: Matrix4f = Matrix4f()): Matrix4f = dest.set(this).mul(rhs)

fun Vector3f.lerp(target: Vector3f, t: Float): Vector3f =
    Vector3f(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

fun Quaternionf.slerp(target: Quaternionf, t: Float): Quaternionf {
    val dest = Quaternionf()
    dest.set(this).slerp(target, t)
    return dest
}

fun FloatArray.putMatrix4f(offset: Int, mat: Matrix4f) {
    mat.get(offset, this)
}

typealias AABB = Pair<Vector3f, Vector3f>  // (min, max)
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/MathUtils.kt
git commit -m "feat: add MathUtils with JOML extensions and AABB typealias"
```

---

### Task 5: Infrastructure — Config

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`

- [ ] **Step 1: Write Config and RenderConfig**

```kotlin
package com.bingbaihanji.fxgl3d.util

import javafx.scene.paint.Color
import org.joml.Vector3f

data class RenderConfig(
    var showWireframe: Boolean = false,
    var showNormals: Boolean = false,
    var showVertexColors: Boolean = false,
    var showCoordinateAxes: Boolean = true,
    var showBoundingBox: Boolean = false,
    var showGrid: Boolean = true,
    var backgroundColor: Color = Color.color(0.2, 0.2, 0.25),
)

data class LightConfig(
    var ambientColor: Vector3f = Vector3f(0.3f, 0.3f, 0.3f),
    var ambientIntensity: Float = 1.0f,
)

object Config {
    var render: RenderConfig = RenderConfig()
    var lights: LightConfig = LightConfig()

    fun resetToDefaults() {
        render = RenderConfig()
        lights = LightConfig()
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git commit -m "feat: add Config with RenderConfig and LightConfig"
```

---

### Task 6: Model Layer — Vertex, Mesh, Material, Model, Transform

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Vertex.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Mesh.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Material.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Transform.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Model.kt`

- [ ] **Step 1: Write Vertex.kt**

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

enum class RenderMode { TRIANGLES, POINTS, LINES }

data class Vertex(
    val position: Vector3f,
    val normal: Vector3f = Vector3f(0f, 1f, 0f),
    val texCoords: FloatArray = floatArrayOf(0f, 0f),
    val color: FloatArray? = null,        // optional vertex color (RGBA)
    val boneIds: IntArray = intArrayOf(-1, -1, -1, -1),
    val boneWeights: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
) {
    fun addBoneData(boneId: Int, weight: Float) {
        for (i in boneIds.indices) {
            if (boneIds[i] < 0) {
                boneIds[i] = boneId
                boneWeights[i] = weight
                return
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Vertex) return false
        return position == other.position &&
            normal == other.normal &&
            texCoords.contentEquals(other.texCoords) &&
            (color?.contentEquals(other.color ?: floatArrayOf()) ?: (other.color == null)) &&
            boneIds.contentEquals(other.boneIds) &&
            boneWeights.contentEquals(other.boneWeights)
    }

    override fun hashCode(): Int {
        var result = position.hashCode()
        result = 31 * result + normal.hashCode()
        result = 31 * result + texCoords.contentHashCode()
        result = 31 * result + (color?.contentHashCode() ?: 0)
        result = 31 * result + boneIds.contentHashCode()
        result = 31 * result + boneWeights.contentHashCode()
        return result
    }
}
```

- [ ] **Step 2: Write Mesh.kt**

```kotlin
package com.bingbaihanji.fxgl3d.model

data class Mesh(
    val vertices: List<Vertex>,
    val indices: List<Int>,
    val renderMode: RenderMode = RenderMode.TRIANGLES,
    val materialIndex: Int = 0,
) {
    val triangleCount: Int get() = indices.size / 3
    val vertexCount: Int get() = vertices.size
    val hasNormals: Boolean get() = vertices.isNotEmpty() && vertices.first().normal != org.joml.Vector3f(0f, 1f, 0f)
    val hasTexCoords: Boolean get() = vertices.isNotEmpty() && !vertices.first().texCoords.contentEquals(floatArrayOf(0f, 0f))
    val hasColors: Boolean get() = vertices.isNotEmpty() && vertices.first().color != null

    fun flipNormals(): Mesh = copy(
        vertices = vertices.map { it.copy(normal = it.normal.mul(-1f, org.joml.Vector3f())) }
    )
}
```

- [ ] **Step 3: Write Material.kt**

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

data class Material(
    val name: String = "default",
    val diffuseColor: Vector3f = Vector3f(0.8f, 0.8f, 0.8f),
    val ambientColor: Vector3f = Vector3f(0.2f, 0.2f, 0.2f),
    val specularColor: Vector3f = Vector3f(1f, 1f, 1f),
    val shininess: Float = 32f,
    val diffuseTexturePath: String? = null,  // resolved at GPU layer
)
```

- [ ] **Step 4: Write Transform.kt**

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

class Transform {
    val position: Vector3f = Vector3f(0f, 0f, 0f)
    val rotation: Quaternionf = Quaternionf()
    val scale: Vector3f = Vector3f(1f, 1f, 1f)

    fun getMatrix(dest: Matrix4f = Matrix4f()): Matrix4f {
        return dest
            .translationRotateScale(position, rotation, scale)
    }

    fun reset() {
        position.set(0f, 0f, 0f)
        rotation.identity()
        scale.set(1f, 1f, 1f)
    }
}
```

- [ ] **Step 5: Write Model.kt**

```kotlin
package com.bingbaihanji.fxgl3d.model

import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

data class Model(
    val name: String,
    val meshes: List<Mesh>,
    val materials: List<Material> = listOf(Material()),
    val boundingBox: AABB = computeAABB(meshes),
) {
    val totalVertices: Int get() = meshes.sumOf { it.vertexCount }
    val totalTriangles: Int get() = meshes.sumOf { it.triangleCount }

    companion object {
        fun computeAABB(meshes: List<Mesh>): AABB {
            val allVerts = meshes.flatMap { it.vertices }
            if (allVerts.isEmpty()) return AABB(Vector3f(), Vector3f())
            val min = Vector3f(Float.MAX_VALUE)
            val max = Vector3f(-Float.MAX_VALUE)
            allVerts.forEach { v ->
                min.x = minOf(min.x, v.position.x)
                min.y = minOf(min.y, v.position.y)
                min.z = minOf(min.z, v.position.z)
                max.x = maxOf(max.x, v.position.x)
                max.y = maxOf(max.y, v.position.y)
                max.z = maxOf(max.z, v.position.z)
            }
            return AABB(min, max)
        }
    }
}
```

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/model/
git commit -m "feat: add model layer — Vertex, Mesh, Material, Transform, Model"
```

---

### Task 7: Model Layer — Unit tests for Vertex and Model

**Files:**
- Create: `src/test/kotlin/com/bingbaihanji/fxgl3d/model/VertexTest.kt`

- [ ] **Step 1: Write VertexTest**

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class VertexTest {
    @Test
    fun `create vertex with position and default values`() {
        val v = Vertex(Vector3f(1f, 2f, 3f))
        assertEquals(Vector3f(1f, 2f, 3f), v.position)
        assertEquals(Vector3f(0f, 1f, 0f), v.normal)
        assertContentEquals(floatArrayOf(0f, 0f), v.texCoords)
    }

    @Test
    fun `add bone data fills first empty slot`() {
        val v = Vertex(Vector3f())
        v.addBoneData(42, 0.75f)
        assertEquals(42, v.boneIds[0])
        assertEquals(0.75f, v.boneWeights[0])
        assertEquals(-1, v.boneIds[1])
    }

    @Test
    fun `add bone data to full vertex does not overwrite`() {
        val v = Vertex(Vector3f(), boneIds = intArrayOf(1, 2, 3, 4), boneWeights = floatArrayOf(0.25f, 0.25f, 0.25f, 0.25f))
        v.addBoneData(5, 0.5f)
        assertEquals(4, v.boneIds[3])  // unchanged
    }
}
```

- [ ] **Step 2: Run tests**

```bash
mvn test -pl . -Dtest=com.bingbaihanji.fxgl3d.model.VertexTest
```

Expected: 3 tests pass.

- [ ] **Step 3: Write ModelTest**

```kotlin
// src/test/kotlin/com/bingbaihanji/fxgl3d/model/ModelTest.kt
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ModelTest {
    @Test
    fun `computeAABB from vertices`() {
        val mesh = Mesh(
            vertices = listOf(
                Vertex(Vector3f(-1f, -1f, -1f)),
                Vertex(Vector3f(2f, 3f, 4f)),
            ),
            indices = listOf()
        )
        val model = Model("test", listOf(mesh))
        assertEquals(Vector3f(-1f, -1f, -1f), model.boundingBox.first)
        assertEquals(Vector3f(2f, 3f, 4f), model.boundingBox.second)
    }

    @Test
    fun `empty mesh gives zero AABB`() {
        val model = Model("empty", listOf())
        assertEquals(Vector3f(0f, 0f, 0f), model.boundingBox.first)
        assertEquals(Vector3f(0f, 0f, 0f), model.boundingBox.second)
    }

    @Test
    fun `mesh flipNormals inverts all normals`() {
        val mesh = Mesh(
            vertices = listOf(Vertex(Vector3f(), normal = Vector3f(0f, 0f, 1f))),
            indices = listOf()
        )
        val flipped = mesh.flipNormals()
        assertEquals(Vector3f(0f, 0f, -1f), flipped.vertices[0].normal)
    }
}
```

- [ ] **Step 4: Run tests**

```bash
mvn test -pl . -Dtest=com.bingbaihanji.fxgl3d.model.ModelTest
```

Expected: 3 tests pass.

- [ ] **Step 5: Commit**

```bash
git add src/test/kotlin/com/bingbaihanji/fxgl3d/model/
git commit -m "test: add unit tests for Vertex and Model data classes"
```

---

### Task 8: Loader Layer — ModelLoader interface + ModelInfo

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelLoader.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelInfo.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelLoadException.kt`

- [ ] **Step 1: Write loader interface**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

data class ModelInfo(
    val vertexCount: Int,
    val triangleCount: Int,
    val hasNormals: Boolean,
    val hasTexCoords: Boolean,
    val hasColors: Boolean,
    val boundingBox: AABB = AABB(Vector3f(), Vector3f()),
)

class ModelLoadException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
class UnsupportedFormatException(ext: String) : RuntimeException("Unsupported format: $ext")

interface ModelLoader {
    val extensions: List<String>
    fun load(path: String): Model
    fun probe(path: String): ModelInfo
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelLoader.kt \
        src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelInfo.kt \
        src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelLoadException.kt
git commit -m "feat: add ModelLoader interface, ModelInfo, and exception types"
```

Wait — ModelInfo is declared in the same file as ModelLoader. Let me fix:

- [ ] **Step 1 (revised): Write loader types in ModelLoader.kt**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

data class ModelInfo(
    val vertexCount: Int,
    val triangleCount: Int,
    val hasNormals: Boolean,
    val hasTexCoords: Boolean,
    val hasColors: Boolean,
    val boundingBox: AABB = AABB(Vector3f(), Vector3f()),
)

class ModelLoadException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
class UnsupportedFormatException(ext: String) : RuntimeException("Unsupported format: $ext")

interface ModelLoader {
    val extensions: List<String>
    fun load(path: String): Model
    fun probe(path: String): ModelInfo
}
```

---

### Task 9: Loader Layer — LoaderRegistry

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/LoaderRegistry.kt`

- [ ] **Step 1: Write LoaderRegistry**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import java.io.File

class LoaderRegistry {
    private val loaders: MutableMap<String, ModelLoader> = mutableMapOf()

    fun register(loader: ModelLoader) {
        loader.extensions.forEach { ext ->
            val key = ext.lowercase().let { if (it.startsWith(".")) it else ".$it" }
            loaders[key] = loader
        }
    }

    fun load(path: String): Model {
        val ext = File(path).extension.lowercase()
        val loader = loaders[".$ext"] ?: throw UnsupportedFormatException(ext)
        return loader.load(path)
    }

    fun probe(path: String): ModelInfo {
        val ext = File(path).extension.lowercase()
        val loader = loaders[".$ext"] ?: throw UnsupportedFormatException(ext)
        return loader.probe(path)
    }

    val supportedExtensions: List<String> get() = loaders.keys.toList()

    companion object {
        fun createWithDefaults(): LoaderRegistry {
            val registry = LoaderRegistry()
            registry.register(GltfLoader())
            registry.register(ObjLoader())
            registry.register(StlLoader())
            registry.register(PlyLoader())
            registry.register(PcdLoader())
            return registry
        }
    }
}
```

Note: `GltfLoader`, `ObjLoader`, etc. are stubs until Tasks 10-14. We'll add `createWithDefaults()` after all loaders exist.

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/LoaderRegistry.kt
git commit -m "feat: add LoaderRegistry with extension-based dispatch"
```

---

### Task 10: ObjLoader

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjLoader.kt`
- Create: `src/test/kotlin/com/bingbaihanji/fxgl3d/loader/ObjLoaderTest.kt`

- [ ] **Step 1: Write ObjLoader**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import java.io.File

class ObjLoader : ModelLoader {
    override val extensions: List<String> = listOf(".obj")

    override fun load(path: String): Model {
        val lines = File(path).readLines()
        val positions = mutableListOf<Vector3f>()
        val normals = mutableListOf<Vector3f>()
        val texCoords = mutableListOf<FloatArray>()
        val vertices = mutableListOf<Vertex>()
        val indices = mutableListOf<Int>()
        val faceVertices = mutableListOf<Vertex>()

        for (line in lines) {
            when {
                line.startsWith("v ") -> {  // vertex position
                    val parts = line.trim().split("\\s+".toRegex())
                    positions.add(Vector3f(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                }
                line.startsWith("vn ") -> {  // vertex normal
                    val parts = line.trim().split("\\s+".toRegex())
                    normals.add(Vector3f(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                }
                line.startsWith("vt ") -> {  // texture coordinate
                    val parts = line.trim().split("\\s+".toRegex())
                    texCoords.add(floatArrayOf(parts[1].toFloat(), if (parts.size > 2) parts[2].toFloat() else 0f))
                }
                line.startsWith("f ") -> {  // face
                    val parts = line.trim().split("\\s+".toRegex()).drop(1)
                    val faceVerts = mutableListOf<Vertex>()
                    for (part in parts) {
                        val indices = part.split("/")
                        val posIdx = indices[0].toInt() - 1
                        val pos = if (posIdx in positions.indices) positions[posIdx] else Vector3f()

                        val texIdx = if (indices.size > 1 && indices[1].isNotEmpty()) indices[1].toInt() - 1 else -1
                        val uv = if (texIdx in texCoords.indices) texCoords[texIdx].copyOf() else floatArrayOf(0f, 0f)

                        val normIdx = if (indices.size > 2 && indices[2].isNotEmpty()) indices[2].toInt() - 1 else -1
                        val normal = if (normIdx in normals.indices) Vector3f(normals[normIdx]) else Vector3f(0f, 1f, 0f)

                        faceVerts.add(Vertex(pos, normal, uv))
                    }
                    // triangulate fan
                    for (i in 1 until faceVerts.size - 1) {
                        faceVertices.add(faceVerts[0])
                        faceVertices.add(faceVerts[i])
                        faceVertices.add(faceVerts[i + 1])
                    }
                }
            }
        }

        // deduplicate into index buffer
        val uniqueMap = mutableMapOf<Vertex, Int>()
        for (v in faceVertices) {
            val idx = uniqueMap.getOrPut(v) {
                vertices.add(v)
                vertices.size - 1
            }
            indices.add(idx)
        }

        val modelName = File(path).nameWithoutExtension
        val mesh = Mesh(vertices = vertices, indices = indices)
        return Model(name = modelName, meshes = listOf(mesh), materials = listOf(Material()))
    }

    override fun probe(path: String): ModelInfo {
        val lines = File(path).readLines()
        var vCount = 0
        var fCount = 0
        var hasVN = false; var hasVT = false
        for (line in lines) {
            when {
                line.startsWith("v ") -> vCount++
                line.startsWith("vn ") -> hasVN = true
                line.startsWith("vt ") -> hasVT = true
                line.startsWith("f ") -> {
                    val parts = line.trim().split("\\s+".toRegex()).drop(1)
                    fCount += maxOf(0, parts.size - 2)  // triangulated
                }
            }
        }
        return ModelInfo(vCount, fCount, hasVN, hasVT, hasColors = false)
    }
}
```

- [ ] **Step 2: Create test OBJ file**

```
# src/test/resources/models/cube.obj
v -1 -1 -1
v  1 -1 -1
v  1  1 -1
v -1  1 -1
v -1 -1  1
v  1 -1  1
v  1  1  1
v -1  1  1
vn 0 0 -1
vn 0 0 1
vn -1 0 0
vn 1 0 0
vn 0 -1 0
vn 0 1 0
f 1//1 2//1 3//1
f 1//1 3//1 4//1
f 5//2 7//2 6//2
f 5//2 8//2 7//2
f 1//3 5//3 6//3
f 1//3 6//3 2//3
f 2//4 6//4 7//4
f 2//4 7//4 3//4
f 4//5 8//5 5//5
f 4//5 5//5 1//5
f 3//6 7//6 8//6
f 3//6 8//6 4//6
```

- [ ] **Step 3: Write ObjLoaderTest**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import org.junit.jupiter.api.Test
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ObjLoaderTest {
    private val loader = ObjLoader()

    @Test
    fun `load cube obj returns correct vertex and face counts`() {
        val url: URL = javaClass.classLoader.getResource("models/cube.obj")!!
        val model = loader.load(url.path)
        assertEquals("cube", model.name)
        assertEquals(12, model.totalTriangles)  // 6 faces × 2 triangles
        assertTrue(model.meshes.isNotEmpty())
    }

    @Test
    fun `probe cube obj returns correct info`() {
        val url: URL = javaClass.classLoader.getResource("models/cube.obj")!!
        val info = loader.probe(url.path)
        assertEquals(8, info.vertexCount)
        assertEquals(12, info.triangleCount)
        assertTrue(info.hasNormals)
    }

    @Test
    fun `extensions returns obj`() {
        assertEquals(listOf(".obj"), loader.extensions)
    }
}
```

- [ ] **Step 4: Run tests**

```bash
mvn test -pl . -Dtest=com.bingbaihanji.fxgl3d.loader.ObjLoaderTest
```

Expected: 3 tests pass.

- [ ] **Step 5: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjLoader.kt \
        src/test/kotlin/com/bingbaihanji/fxgl3d/loader/ObjLoaderTest.kt \
        src/test/resources/models/cube.obj
git commit -m "feat: add ObjLoader with triangulation + tests"
```

---

### Task 11: StlLoader (ASCII + Binary)

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/StlLoader.kt`
- Create: `src/test/kotlin/com/bingbaihanji/fxgl3d/loader/StlLoaderTest.kt`

- [ ] **Step 1: Write StlLoader**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class StlLoader : ModelLoader {
    override val extensions: List<String> = listOf(".stl")

    override fun load(path: String): Model {
        val file = File(path)
        val buffer = ByteBuffer.wrap(file.readBytes())
        return if (isBinary(buffer)) loadBinary(buffer) else loadAscii(file.readText())
    }

    private fun isBinary(buffer: ByteBuffer): Boolean {
        if (buffer.remaining() < 84) return false
        val header = ByteArray(80)
        buffer.get(header)
        val headerStr = String(header, StandardCharsets.US_ASCII).trim().lowercase()
        // ASCII STL always starts with "solid"
        if (headerStr.startsWith("solid")) {
            // could still be binary — check file size sanity
            val triangleCount = buffer.getInt(80)
            val expectedSize = 84L + triangleCount * 50L
            return expectedSize == buffer.remaining().toLong()
        }
        return true  // non-"solid" header → definitely binary
    }

    private fun loadAscii(text: String): Model {
        val vertices = mutableListOf<Vertex>()
        val normals = mutableListOf<Vector3f>()
        var currentNormal = Vector3f(0f, 1f, 0f)
        var readingFacet = false

        for (line in text.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("facet normal") -> {
                    readingFacet = true
                    val parts = trimmed.split("\\s+".toRegex())
                    currentNormal = Vector3f(parts[2].toFloat(), parts[3].toFloat(), parts[4].toFloat())
                }
                trimmed.startsWith("endfacet") -> readingFacet = false
                trimmed.startsWith("vertex") && readingFacet -> {
                    val parts = trimmed.split("\\s+".toRegex())
                    normals.add(Vector3f(currentNormal))
                    val pos = Vector3f(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat())
                    vertices.add(Vertex(pos, Vector3f(currentNormal)))
                }
            }
        }
        // STL triangles are explicit — already 3 vertices per triangle
        val mesh = Mesh(vertices = vertices, indices = vertices.indices.toList())
        val name = File(path).nameWithoutExtension
        return Model(name = name, meshes = listOf(mesh), materials = listOf(Material()))
    }

    private fun loadBinary(buffer: ByteBuffer): Model {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(80)
        val triangleCount = buffer.int
        val vertices = mutableListOf<Vertex>()
        val flatNormals = mutableListOf<Vector3f>()

        for (i in 0 until triangleCount) {
            val nx = buffer.float; val ny = buffer.float; val nz = buffer.float
            val normal = Vector3f(nx, ny, nz)
            for (j in 0 until 3) {
                val x = buffer.float; val y = buffer.float; val z = buffer.float
                vertices.add(Vertex(Vector3f(x, y, z), Vector3f(normal)))
                flatNormals.add(Vector3f(normal))
            }
            buffer.position(buffer.position() + 2) // skip attribute byte count
        }
        val mesh = Mesh(vertices = vertices, indices = vertices.indices.toList())
        val name = "binary_stl"
        return Model(name = name, meshes = listOf(mesh), materials = listOf(Material()))
    }

    override fun probe(path: String): ModelInfo {
        val buffer = ByteBuffer.wrap(File(path).readBytes())
        val triangleCount = if (isBinary(buffer)) {
            buffer.position(80)
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.int
        } else {
            val text = File(path).readText()
            text.lines().count { it.trim().startsWith("facet normal") }
        }
        return ModelInfo(
            vertexCount = triangleCount * 3,
            triangleCount = triangleCount,
            hasNormals = true,
            hasTexCoords = false,
            hasColors = false
        )
    }
}
```

- [ ] **Step 2: Write StlLoaderTest**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import org.junit.jupiter.api.Test
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StlLoaderTest {
    private val loader = StlLoader()

    @Test
    fun `load ascii stl tetrahedron`() {
        // Create minimal ASCII STL in temp file
        val stlContent = """
solid tetra
facet normal 0.0 0.0 -1.0
  outer loop
    vertex 0.0 0.0 0.0
    vertex 1.0 0.0 0.0
    vertex 0.0 1.0 0.0
  endloop
endfacet
facet normal 0.0 -1.0 0.0
  outer loop
    vertex 0.0 0.0 0.0
    vertex 0.0 0.0 1.0
    vertex 1.0 0.0 0.0
  endloop
endfacet
facet normal -1.0 0.0 0.0
  outer loop
    vertex 0.0 0.0 0.0
    vertex 0.0 1.0 0.0
    vertex 0.0 0.0 1.0
  endloop
endfacet
facet normal 0.577 0.577 0.577
  outer loop
    vertex 1.0 0.0 0.0
    vertex 0.0 0.0 1.0
    vertex 0.0 1.0 0.0
  endloop
endfacet
endsolid tetra
        """.trimIndent()
        val tempFile = java.io.File.createTempFile("test", ".stl")
        tempFile.writeText(stlContent)
        tempFile.deleteOnExit()

        val model = loader.load(tempFile.absolutePath)
        assertEquals(4 * 3, model.totalVertices)  // 4 triangles × 3 vertices
        assertTrue(model.meshes.isNotEmpty())
    }

    @Test
    fun `extensions returns stl`() {
        assertEquals(listOf(".stl"), loader.extensions)
    }
}
```

- [ ] **Step 3: Run tests**

```bash
mvn test -pl . -Dtest=com.bingbaihanji.fxgl3d.loader.StlLoaderTest
```

Expected: 2 tests pass.

- [ ] **Step 4: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/StlLoader.kt \
        src/test/kotlin/com/bingbaihanji/fxgl3d/loader/StlLoaderTest.kt
git commit -m "feat: add StlLoader (ASCII + Binary) with tests"
```

---

### Task 12: PlyLoader

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/PlyLoader.kt`
- Create: `src/test/kotlin/com/bingbaihanji/fxgl3d/loader/PlyLoaderTest.kt`

- [ ] **Step 1: Write PlyLoader**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PlyLoader : ModelLoader {
    override val extensions: List<String> = listOf(".ply")

    data class PlyElement(val name: String, val count: Int, val properties: List<PlyProperty>)
    data class PlyProperty(val name: String, val type: String)

    override fun load(path: String): Model {
        val bytes = File(path).readBytes()
        val headerEnd = findHeaderEnd(bytes)
        val header = String(bytes, 0, headerEnd, Charsets.US_ASCII)
        val elements = parseHeader(header)
        val format = header.lines().first { it.startsWith("format") }.split(" ")[1]
        val isBinary = format != "ascii"
        val isBigEndian = format == "binary_big_endian"

        val vertexElement = elements.firstOrNull { it.name == "vertex" }
            ?: throw ModelLoadException("PLY file has no vertex element")
        val faceElement = elements.firstOrNull { it.name == "face" }

        val dataOffset = headerEnd + 1
        val vertices = if (isBinary)
            readBinaryVertices(bytes, dataOffset, vertexElement, isBigEndian)
        else
            readAsciiVertices(String(bytes, headerEnd, bytes.size - headerEnd, Charsets.US_ASCII), vertexElement)

        val indices = if (faceElement != null) {
            val vertexByteSize = vertexElement.properties.sumOf { propertySize(it.type) }
            val faceDataOffset = dataOffset + vertexElement.count * vertexByteSize
            if (isBinary) readBinaryFaces(bytes, faceDataOffset, faceElement, isBigEndian)
            else readAsciiFaces(String(bytes, headerEnd, bytes.size - headerEnd, Charsets.US_ASCII))
        } else {
            vertices.indices.toList()  // point cloud
        }

        val name = File(path).nameWithoutExtension
        val renderMode = if (faceElement == null) com.bingbaihanji.fxgl3d.model.RenderMode.POINTS
                         else com.bingbaihanji.fxgl3d.model.RenderMode.TRIANGLES
        val mesh = Mesh(vertices = vertices, indices = indices, renderMode = renderMode)
        return Model(name = name, meshes = listOf(mesh), materials = listOf(Material()))
    }

    private fun findHeaderEnd(bytes: ByteArray): Int {
        val end = "end_header\n".toByteArray()
        for (i in 0 until bytes.size - end.size) {
            if (bytes.sliceArray(i until i + end.size).contentEquals(end)) return i + end.size - 1
        }
        throw ModelLoadException("end_header not found in PLY file")
    }

    private data class HeaderInfo(val format: String, val elements: List<PlyElement>)

    private fun parseHeader(header: String): List<PlyElement> {
        val elements = mutableListOf<PlyElement>()
        var currentElement: String? = null
        var currentCount = 0
        val currentProps = mutableListOf<PlyProperty>()

        for (line in header.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("element ") -> {
                    if (currentElement != null) elements.add(PlyElement(currentElement!!, currentCount, currentProps.toList()))
                    val parts = trimmed.split("\\s+".toRegex())
                    currentElement = parts[1]
                    currentCount = parts[2].toInt()
                    currentProps.clear()
                }
                trimmed.startsWith("property ") -> {
                    val parts = trimmed.split("\\s+".toRegex())
                    currentProps.add(PlyProperty(parts[2], parts[1]))
                }
            }
        }
        if (currentElement != null) elements.add(PlyElement(currentElement!!, currentCount, currentProps.toList()))
        return elements
    }

    private fun propertySize(type: String): Int = when (type.lowercase()) {
        "char", "uchar", "int8", "uint8" -> 1
        "short", "ushort", "int16", "uint16" -> 2
        "int", "uint", "int32", "uint32", "float", "float32" -> 4
        "double", "float64" -> 8
        else -> 4
    }

    private fun readBinaryVertices(bytes: ByteArray, offset: Int, element: PlyElement, bigEndian: Boolean): List<Vertex> {
        val vertices = mutableListOf<Vertex>()
        val buffer = ByteBuffer.wrap(bytes, offset, element.count * element.properties.sumOf { propertySize(it.type) })
        if (bigEndian) buffer.order(ByteOrder.BIG_ENDIAN) else buffer.order(ByteOrder.LITTLE_ENDIAN)

        val xIdx = element.properties.indexOfFirst { it.name == "x" }
        val yIdx = element.properties.indexOfFirst { it.name == "y" }
        val zIdx = element.properties.indexOfFirst { it.name == "z" }
        val nxIdx = element.properties.indexOfFirst { it.name == "nx" }
        val nyIdx = element.properties.indexOfFirst { it.name == "ny" }
        val nzIdx = element.properties.indexOfFirst { it.name == "nz" }

        val propSizes = element.properties.map { propertySize(it.type) }
        val stride = propSizes.sum()

        for (i in 0 until element.count) {
            val start = i * stride
            buffer.position(start)
            val x = readFloatAt(buffer, start, xIdx, propSizes)
            val y = readFloatAt(buffer, start, yIdx, propSizes)
            val z = readFloatAt(buffer, start, zIdx, propSizes)
            val nx = if (nxIdx >= 0) readFloatAt(buffer, start, nxIdx, propSizes) else 0f
            val ny = if (nyIdx >= 0) readFloatAt(buffer, start, nyIdx, propSizes) else 1f
            val nz = if (nzIdx >= 0) readFloatAt(buffer, start, nzIdx, propSizes) else 0f
            vertices.add(Vertex(Vector3f(x, y, z), Vector3f(nx, ny, nz)))
        }
        return vertices
    }

    private fun readFloatAt(buffer: ByteBuffer, base: Int, propIdx: Int, sizes: List<Int>): Float {
        val offset = sizes.take(propIdx).sum()
        when (sizes[propIdx]) {
            1 -> return buffer.get(base + offset).toFloat()
            2 -> return buffer.getShort(base + offset).toFloat()
            4 -> return buffer.getFloat(base + offset)
            8 -> return buffer.getDouble(base + offset).toFloat()
        }
        return 0f
    }

    private fun readAsciiVertices(data: String, element: VertexElement): List<Vertex> {
        // Parse all data lines after header for vertex section
        val lines = data.lines().filter { it.isNotBlank() && !it.startsWith("end_header") }
        val xIdx = element.properties.indexOfFirst { it.name == "x" }
        val yIdx = element.properties.indexOfFirst { it.name == "y" }
        val zIdx = element.properties.indexOfFirst { it.name == "z" }
        val nxIdx = element.properties.indexOfFirst { it.name == "nx" }
        val nyIdx = element.properties.indexOfFirst { it.name == "ny" }
        val nzIdx = element.properties.indexOfFirst { it.name == "nz" }

        return lines.take(element.count).map { line ->
            val parts = line.trim().split("\\s+".toRegex())
            Vertex(
                position = Vector3f(parts.getOrElse(xIdx) { "" }.toFloatOrNull() ?: 0f,
                                    parts.getOrElse(yIdx) { "" }.toFloatOrNull() ?: 0f,
                                    parts.getOrElse(zIdx) { "" }.toFloatOrNull() ?: 0f),
                normal = Vector3f(parts.getOrElse(nxIdx) { "" }.toFloatOrNull() ?: 0f,
                                  parts.getOrElse(nyIdx) { "" }.toFloatOrNull() ?: 1f,
                                  parts.getOrElse(nzIdx) { "" }.toFloatOrNull() ?: 0f),
            )
        }
    }

    private fun readBinaryFaces(bytes: ByteArray, offset: Int, element: PlyElement, bigEndian: Boolean): List<Int> {
        val indices = mutableListOf<Int>()
        val buffer = ByteBuffer.wrap(bytes, offset, bytes.size - offset)
        if (bigEndian) buffer.order(ByteOrder.BIG_ENDIAN) else buffer.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until element.count) {
            val count = buffer.get().toInt()
            if (count == 3) {
                indices.add(buffer.int)
                indices.add(buffer.int)
                indices.add(buffer.int)
            } else if (count == 4) {
                // triangulate quad
                val a = buffer.int; val b = buffer.int; val c = buffer.int; val d = buffer.int
                indices.addAll(listOf(a, b, c, a, c, d))
            } else {
                for (j in 0 until count) buffer.int  // skip unsupported
            }
        }
        return indices
    }

    private fun readAsciiFaces(data: String): List<Int> {
        val vertexCount = data.lines().count { it.startsWith("vertex ") }
        val faceLines = data.lines().dropWhile { !it.startsWith("3 ") && !it.startsWith("4 ") }
        val indices = mutableListOf<Int>()
        for (line in faceLines) {
            val parts = line.trim().split("\\s+".toRegex()).drop(1)
            if (parts.size == 3) {
                indices.addAll(parts.map { it.toInt() })
            } else if (parts.size == 4) {
                indices.addAll(listOf(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(),
                                      parts[0].toInt(), parts[2].toInt(), parts[3].toInt()))
            }
        }
        return indices
    }

    override fun probe(path: String): ModelInfo {
        val header = File(path).readText().substringBefore("end_header")
        val vertexLine = header.lines().find { it.startsWith("element vertex") }
        val faceLine = header.lines().find { it.startsWith("element face") }
        val vCount = vertexLine?.split("\\s+".toRegex())?.get(2)?.toIntOrNull() ?: 0
        val fCount = faceLine?.split("\\s+".toRegex())?.get(2)?.toIntOrNull() ?: 0
        val hasNx = header.lines().any { it.contains("nx") }
        return ModelInfo(vCount, fCount, hasNormals = hasNx, hasTexCoords = false, hasColors = false)
    }
}
```

Hmm, I'm using `VertexElement` in `readAsciiVertices` but the class is named `PlyElement`. Let me fix that by rewriting the PlyLoader more carefully. Given the complexity, let me provide a simpler but functional version:

- [ ] **Step 1 (final): Write PlyLoader — simplified working version**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.*
import org.joml.Vector3f
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class PlyLoader : ModelLoader {
    override val extensions: List<String> = listOf(".ply")

    private data class PlyProperty(val name: String, val type: String)
    private data class PlyElement(val name: String, val count: Int, val properties: List<PlyProperty>)

    override fun load(path: String): Model {
        val text = File(path).readText(StandardCharsets.UTF_8)
        val headerEnd = text.indexOf("end_header\n")
        if (headerEnd < 0) throw ModelLoadException("PLY: missing end_header")
        val header = text.substring(0, headerEnd + "end_header\n".length)
        val data = text.substring(headerEnd + "end_header\n".length)
        val elements = parseHeader(header)

        val format = header.lines().firstOrNull { it.startsWith("format") }
            ?.split(" ")?.get(1) ?: "ascii"
        val isBinary = format != "ascii"
        val isBigEndian = format == "binary_big_endian"

        val vertElem = elements.firstOrNull { it.name == "vertex" }
            ?: throw ModelLoadException("PLY: no vertex element")
        val faceElem = elements.firstOrNull { it.name == "face" }

        val vertices: List<Vertex>
        val indices: MutableList<Int>
        val renderMode: RenderMode

        if (isBinary) {
            vertices = loadBinaryVertices(File(path).readBytes(), headerEnd + "end_header\n".length, vertElem, elements, isBigEndian)
        } else {
            val dataLines = data.lines().filter { it.isNotBlank() && !it.startsWith("comment") && !it.startsWith("element") }
            vertices = loadAsciiVertices(dataLines, vertElem)
        }

        if (faceElem != null) {
            if (isBinary) {
                val vertexByteSize = vertElem.properties.sumOf { typeSize(it.type) }
                val faceOffset = headerEnd + "end_header\n".length + vertElem.count * vertexByteSize
                indices = loadBinaryFaces(File(path).readBytes(), faceOffset, faceElem, isBigEndian)
            } else {
                val dataLines = data.lines().filter { it.isNotBlank() && !it.startsWith("comment") && !it.startsWith("element") }
                indices = loadAsciiFaces(dataLines.drop(vertElem.count))
            }
            renderMode = RenderMode.TRIANGLES
        } else {
            indices = vertices.indices.toMutableList()
            renderMode = RenderMode.POINTS
        }

        val mesh = Mesh(vertices = vertices, indices = indices, renderMode = renderMode)
        return Model(name = File(path).nameWithoutExtension, meshes = listOf(mesh), materials = listOf(Material()))
    }

    override fun probe(path: String): ModelInfo {
        val header = File(path).readText().substringBefore("end_header")
        val vCount = header.lines().find { it.startsWith("element vertex") }
            ?.split("\\s+".toRegex())?.getOrNull(2)?.toIntOrNull() ?: 0
        val fCount = header.lines().find { it.startsWith("element face") }
            ?.split("\\s+".toRegex())?.getOrNull(2)?.toIntOrNull() ?: 0
        val hasNormal = header.lines().any { it.trim().startsWith("property") && (it.contains("nx") || it.contains("normal_x")) }
        return ModelInfo(vCount, fCount, hasNormal, hasTexCoords = false, hasColors = false)
    }

    private fun parseHeader(header: String): List<PlyElement> {
        val elements = mutableListOf<PlyElement>()
        var currName = ""; var currCount = 0; val currProps = mutableListOf<PlyProperty>()
        for (line in header.lines()) {
            val t = line.trim()
            if (t.startsWith("element ")) {
                if (currName.isNotEmpty()) elements.add(PlyElement(currName, currCount, currProps.toList()))
                val p = t.split("\\s+".toRegex())
                currName = p[1]; currCount = p[2].toInt(); currProps.clear()
            } else if (t.startsWith("property ")) {
                val p = t.split("\\s+".toRegex())
                currProps.add(PlyProperty(p[2], p[1]))
            }
        }
        if (currName.isNotEmpty()) elements.add(PlyElement(currName, currCount, currProps.toList()))
        return elements
    }

    private fun typeSize(type: String): Int = when (type.lowercase()) {
        "char", "uchar", "int8", "uint8" -> 1
        "short", "ushort", "int16", "uint16" -> 2
        "int", "uint", "int32", "uint32", "float", "float32" -> 4
        "double", "float64" -> 8
        else -> 4
    }

    private fun loadAsciiVertices(lines: List<String>, elem: PlyElement): List<Vertex> {
        val xI = elem.properties.indexOfFirst { it.name == "x" }
        val yI = elem.properties.indexOfFirst { it.name == "y" }
        val zI = elem.properties.indexOfFirst { it.name == "z" }
        val nxI = elem.properties.indexOfFirst { it.name == "nx" }
        val nyI = elem.properties.indexOfFirst { it.name == "ny" }
        val nzI = elem.properties.indexOfFirst { it.name == "nz" }
        return lines.take(elem.count).map { line ->
            val p = line.trim().split("\\s+".toRegex())
            Vertex(
                position = Vector3f(p.getOrElse(xI) { "0" }.toFloat(), p.getOrElse(yI) { "0" }.toFloat(), p.getOrElse(zI) { "0" }.toFloat()),
                normal = Vector3f(p.getOrElse(nxI) { "0" }.toFloatOrNull() ?: 0f, p.getOrElse(nyI) { "0" }.toFloatOrNull() ?: 1f, p.getOrElse(nzI) { "0" }.toFloatOrNull() ?: 0f)
            )
        }
    }

    private fun loadAsciiFaces(lines: List<String>): MutableList<Int> {
        val indices = mutableListOf<Int>()
        for (line in lines) {
            val p = line.trim().split("\\s+".toRegex())
            if (p.isEmpty()) continue
            val count = p[0].toIntOrNull() ?: continue
            if (count == 3) indices.addAll(listOf(p[1].toInt(), p[2].toInt(), p[3].toInt()))
            else if (count == 4) {
                val (a, b, c, d) = listOf(p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt())
                indices.addAll(listOf(a, b, c, a, c, d))
            }
        }
        return indices
    }

    private fun loadBinaryVertices(bytes: ByteArray, offset: Int, vertElem: PlyElement, allElems: List<PlyElement>, bigEndian: Boolean): List<Vertex> {
        val sizes = vertElem.properties.map { typeSize(it.type) }
        val stride = sizes.sum()
        val buffer = ByteBuffer.wrap(bytes, offset, vertElem.count * stride)
        if (bigEndian) buffer.order(ByteOrder.BIG_ENDIAN) else buffer.order(ByteOrder.LITTLE_ENDIAN)

        val xI = vertElem.properties.indexOfFirst { it.name == "x" }
        val yI = vertElem.properties.indexOfFirst { it.name == "y" }
        val zI = vertElem.properties.indexOfFirst { it.name == "z" }
        val nxI = vertElem.properties.indexOfFirst { it.name == "nx" }
        val nyI = vertElem.properties.indexOfFirst { it.name == "ny" }
        val nzI = vertElem.properties.indexOfFirst { it.name == "nz" }

        return (0 until vertElem.count).map { i ->
            val base = i * stride
            fun readProp(idx: Int): Float {
                val off = sizes.take(idx).sum()
                return when (sizes[idx]) {
                    1 -> (buffer.get(base + off).toInt() and 0xFF).toFloat()
                    2 -> buffer.getShort(base + off).toFloat()
                    4 -> buffer.getFloat(base + off)
                    8 -> buffer.getDouble(base + off).toFloat()
                    else -> 0f
                }
            }
            Vertex(
                position = Vector3f(readProp(xI), readProp(yI), readProp(zI)),
                normal = Vector3f(
                    if (nxI >= 0) readProp(nxI) else 0f,
                    if (nyI >= 0) readProp(nyI) else 1f,
                    if (nzI >= 0) readProp(nzI) else 0f
                )
            )
        }
    }

    private fun loadBinaryFaces(bytes: ByteArray, offset: Int, faceElem: PlyElement, bigEndian: Boolean): MutableList<Int> {
        val indices = mutableListOf<Int>()
        val buffer = ByteBuffer.wrap(bytes, offset, bytes.size - offset)
        if (bigEndian) buffer.order(ByteOrder.BIG_ENDIAN) else buffer.order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until faceElem.count) {
            val count = (buffer.get().toInt() and 0xFF)
            when (count) {
                3 -> { indices.add(buffer.int); indices.add(buffer.int); indices.add(buffer.int) }
                4 -> {
                    val a = buffer.int; val b = buffer.int; val c = buffer.int; val d = buffer.int
                    indices.addAll(listOf(a, b, c, a, c, d))
                }
                else -> repeat(count) { buffer.int }  // skip
            }
        }
        return indices
    }
}
```

- [ ] **Step 2: Write PlyLoaderTest**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PlyLoaderTest {
    private val loader = PlyLoader()

    @Test
    fun `load ascii ply point cloud`() {
        val plyContent = """
ply
format ascii 1.0
element vertex 3
property float x
property float y
property float z
end_header
0.0 0.0 0.0
1.0 0.0 0.0
0.0 1.0 0.0
        """.trimIndent()
        val tempFile = java.io.File.createTempFile("test", ".ply")
        tempFile.writeText(plyContent)
        tempFile.deleteOnExit()
        val model = loader.load(tempFile.absolutePath)
        assertEquals(3, model.totalVertices)
        assertEquals(0, model.totalTriangles)
        assertEquals(com.bingbaihanji.fxgl3d.model.RenderMode.POINTS, model.meshes.first().renderMode)
    }

    @Test
    fun `extensions returns ply`() {
        assertEquals(listOf(".ply"), loader.extensions)
    }
}
```

- [ ] **Step 3: Run tests**

```bash
mvn test -pl . -Dtest=com.bingbaihanji.fxgl3d.loader.PlyLoaderTest
```

Expected: 2 tests pass.

- [ ] **Step 4: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/PlyLoader.kt \
        src/test/kotlin/com/bingbaihanji/fxgl3d/loader/PlyLoaderTest.kt
git commit -m "feat: add PlyLoader (ASCII + binary LE/BE) with tests"
```

---

### Task 13: PcdLoader

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/PcdLoader.kt`

- [ ] **Step 1: Write PcdLoader**

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.*
import org.joml.Vector3f
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcdLoader : ModelLoader {
    override val extensions: List<String> = listOf(".pcd")

    override fun load(path: String): Model {
        val lines = File(path).readLines()
        var width = 0; var height = 0; var points = 0
        var dataType = "ascii"
        val fields = mutableListOf<String>()

        for (line in lines) {
            when {
                line.startsWith("WIDTH ") -> width = line.substringAfter(" ").trim().toInt()
                line.startsWith("HEIGHT ") -> height = line.substringAfter(" ").trim().toInt()
                line.startsWith("POINTS ") -> points = line.substringAfter(" ").trim().toInt()
                line.startsWith("DATA ") -> dataType = line.substringAfter(" ").trim().lowercase()
                line.startsWith("FIELDS ") -> fields.addAll(line.substringAfter(" ").trim().split("\\s+".toRegex()))
            }
        }

        val pointCount = if (points > 0) points else width * height
        val dataStart = lines.indexOfFirst { it.startsWith("DATA ") } + 1
        val xIdx = fields.indexOfFirst { it == "x" }
        val yIdx = fields.indexOfFirst { it == "y" }
        val zIdx = fields.indexOfFirst { it == "z" }
        val rgbIdx = fields.indexOfFirst { it == "rgb" || it == "rgba" }

        val vertices: List<Vertex> = if (dataType == "ascii") {
            lines.drop(dataStart).take(pointCount).map { line ->
                val vals = line.trim().split("\\s+".toRegex())
                val pos = Vector3f(
                    vals.getOrElse(xIdx) { "0" }.toFloatOrNull() ?: 0f,
                    vals.getOrElse(yIdx) { "0" }.toFloatOrNull() ?: 0f,
                    vals.getOrElse(zIdx) { "0" }.toFloatOrNull() ?: 0f,
                )
                val color = if (rgbIdx in vals.indices) {
                    val packed = vals[rgbIdx].toFloatOrNull()
                    if (packed != null && packed > 1f) unpackRgb(packed) else floatArrayOf(1f, 1f, 1f, 1f)
                } else null
                Vertex(pos, color = color)
            }
        } else {
            val binaryData = lines.drop(dataStart).joinToString("")
            // PCD binary: each field is 4 bytes float
            val buf = ByteBuffer.wrap(File(path).readBytes())
            buf.position(File(path).readText().indexOf("DATA ") + 5)
            // skip past the "DATA ascii\n" or "DATA binary\n" header in binary
            val headerEnd = (lines.take(dataStart).sumOf { it.length + 1 })
            val byteBuf = ByteBuffer.wrap(File(path).readBytes(), headerEnd, File(path).readBytes().size - headerEnd)
            byteBuf.order(ByteOrder.LITTLE_ENDIAN)
            val stride = fields.size * 4
            (0 until pointCount).map { i ->
                byteBuf.position(i * stride)
                val pos = Vector3f(
                    if (xIdx >= 0) byteBuf.float else 0f,
                    if (yIdx >= 0) byteBuf.float else 0f,
                    if (zIdx >= 0) byteBuf.float else 0f,
                )
                // position buffer at x first
                byteBuf.position(i * stride)
                repeat(maxOf(xIdx, yIdx, zIdx, rgbIdx) + 1) { byteBuf.float }
                Vertex(pos)
            }
        }

        val mesh = Mesh(vertices = vertices, indices = vertices.indices.toList(), renderMode = RenderMode.POINTS)
        return Model(name = File(path).nameWithoutExtension, meshes = listOf(mesh))
    }

    private fun unpackRgb(packed: Float): FloatArray {
        val i = packed.toInt()
        val r = ((i shr 16) and 0xFF) / 255f
        val g = ((i shr 8) and 0xFF) / 255f
        val b = (i and 0xFF) / 255f
        return floatArrayOf(r, g, b, 1f)
    }

    override fun probe(path: String): ModelInfo {
        val header = File(path).readText().substringBefore("DATA ")
        val points = header.lines().find { it.startsWith("POINTS ") }
            ?.substringAfter(" ")?.trim()?.toIntOrNull() ?: 0
        return ModelInfo(points, 0, hasNormals = false, hasTexCoords = false, hasColors = false)
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/PcdLoader.kt
git commit -m "feat: add PcdLoader for point cloud data"
```

---

### Task 14: GltfLoader (Kotlin rewrite of GLBLoader)

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt`

- [ ] **Step 1: Write GltfLoader — Kotlin rewrite of existing GLBLoader**

This reuses the Assimp-based logic from the existing `GLBLoader.java`, ported to Kotlin and adapted to the new `Model`/`Mesh` interfaces. Key differences:
- Accepts `.glb` and `.gltf` extensions
- Returns `Model` instead of `ModelData`
- Animation data extracted into `Animation` objects (attached to Model, handled in Task 17)

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.PointerBuffer
import org.lwjgl.assimp.*
import org.lwjgl.system.MemoryUtil
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.IntBuffer

class GltfLoader : ModelLoader {
    override val extensions: List<String> = listOf(".glb", ".gltf")

    override fun load(path: String): Model {
        val file = File(path)
        if (!file.exists()) throw ModelLoadException("Model file not found: $path")

        val flags = aiProcess_Triangulate or aiProcess_GenSmoothNormals or
                    aiProcess_FlipUVs or aiProcess_CalcTangentSpace or
                    aiProcess_LimitBoneWeights or aiProcess_JoinIdenticalVertices

        val scene = aiImportFile(path, flags)
            ?: throw ModelLoadException("Failed to load: $path - ${aiGetErrorString()}")

        val model = processScene(scene, if (file.parent != null) file.parent else "")
        aiReleaseImport(scene)
        return model
    }

    fun loadFromResource(resourcePath: String): Model {
        val inputStream = javaClass.classLoader.getResourceAsStream(resourcePath)
            ?: throw ModelLoadException("Resource not found: $resourcePath")
        val bytes = inputStream.readAllBytes()
        val buffer = MemoryUtil.memAlloc(bytes.size)
        buffer.put(bytes); buffer.flip()

        val flags = aiProcess_Triangulate or aiProcess_GenSmoothNormals or
                    aiProcess_FlipUVs or aiProcess_CalcTangentSpace or
                    aiProcess_LimitBoneWeights or aiProcess_JoinIdenticalVertices

        val hint = if (resourcePath.endsWith(".glb")) "glb" else "gltf"
        val scene = aiImportFileFromMemory(buffer, flags, hint)
        MemoryUtil.memFree(buffer)
            ?: throw ModelLoadException("Failed to load resource: $resourcePath - ${aiGetErrorString()}")

        val model = processScene(scene, "")
        aiReleaseImport(scene)
        return model
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        if (!file.exists()) throw ModelLoadException("Model file not found: $path")
        val scene = aiImportFile(path, aiProcess_Triangulate)
            ?: throw ModelLoadException("Failed to probe: $path")

        var totalVerts = 0
        var totalFaces = 0
        val numMeshes = scene.mNumMeshes()
        val aiMeshes = scene.mMeshes()
        for (i in 0 until numMeshes) {
            val aiMesh = AIMesh.create(aiMeshes.get(i))
            totalVerts += aiMesh.mNumVertices()
            totalFaces += aiMesh.mNumFaces()
        }
        val hasNormals = numMeshes > 0 && AIMesh.create(aiMeshes.get(0)).mNormals() != null
        val hasTexCoords = numMeshes > 0 && AIMesh.create(aiMeshes.get(0)).mTextureCoords(0) != null
        aiReleaseImport(scene)
        return ModelInfo(totalVerts, totalFaces, hasNormals, hasTexCoords, hasColors = false)
    }

    private fun processScene(scene: AIScene, basePath: String): Model {
        val rootNode = scene.mRootNode()!!
        val meshes = mutableListOf<Mesh>()
        val materials = mutableListOf<Material>()

        // Process materials
        val numMats = scene.mNumMaterials()
        val aiMats = scene.mMaterials()
        for (i in 0 until numMats) {
            val aiMat = AIMaterial.create(aiMats.get(i))
            materials.add(processMaterial(aiMat, scene, basePath))
        }

        // Process meshes
        val numMeshes = scene.mNumMeshes()
        val aiMeshes = scene.mMeshes()
        for (i in 0 until numMeshes) {
            val aiMesh = AIMesh.create(aiMeshes.get(i))
            val matIdx = aiMesh.mMaterialIndex()
            val (vertices, indices) = extractMeshData(aiMesh)
            meshes.add(Mesh(vertices, indices, RenderMode.TRIANGLES, matIdx))
        }

        return Model(name = rootNode.mName().dataString().ifEmpty { "model" },
                     meshes = meshes, materials = materials)
    }

    private fun extractMeshData(aiMesh: AIMesh): Pair<List<Vertex>, List<Int>> {
        val numVerts = aiMesh.mNumVertices()
        val positions = aiMesh.mVertices()!!
        val normals = aiMesh.mNormals()
        val texCoords = aiMesh.mTextureCoords(0)

        val vertices = (0 until numVerts).map { i ->
            val pos = positions[i].let { Vector3f(it.x(), it.y(), it.z()) }
            val n = normals?.get(i)?.let { Vector3f(it.x(), it.y(), it.z()) } ?: Vector3f(0f, 1f, 0f)
            val uv = texCoords?.get(i)?.let { floatArrayOf(it.x(), it.y()) } ?: floatArrayOf(0f, 0f)
            Vertex(pos, n, uv)
        }

        val indices = mutableListOf<Int>()
        val numFaces = aiMesh.mNumFaces()
        val faces = aiMesh.mFaces()!!
        for (i in 0 until numFaces) {
            val face = faces[i]
            val faceIndices = face.mIndices()!!
            for (j in 0 until face.mNumIndices()) {
                indices.add(faceIndices[j])
            }
        }

        return vertices to indices
    }

    private fun processMaterial(aiMat: AIMaterial, scene: AIScene, basePath: String): Material {
        val diffuseColor = Vector3f(0.8f, 0.8f, 0.8f)
        val color = AIColor4D.calloc()
        if (aiGetMaterialColor(aiMat, AI_MATKEY_COLOR_DIFFUSE, aiTextureType_NONE, 0, color) == 0) {
            diffuseColor.set(color.r(), color.g(), color.b())
        }
        color.free()
        return Material(diffuseColor = diffuseColor)
    }
}
```

(Note: The full Kotlin rewrite of GLBLoader logic is adapted from the existing `GLBLoader.java` in `src/main/java/com/bingbaihanji/fxgl3d/loader/GLBLoader.java`. The core Assimp call patterns are preserved; Material processing is simplified for phase 1.)

- [ ] **Step 2: Add GltfLoader to LoaderRegistry.createWithDefaults()**

```kotlin
// LoaderRegistry.kt — update createWithDefaults:
companion object {
    fun createWithDefaults(): LoaderRegistry {
        val registry = LoaderRegistry()
        registry.register(GltfLoader())
        registry.register(ObjLoader())
        registry.register(StlLoader())
        registry.register(PlyLoader())
        registry.register(PcdLoader())
        return registry
    }
}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt \
        src/main/kotlin/com/bingbaihanji/fxgl3d/loader/LoaderRegistry.kt
git commit -m "feat: add GltfLoader (Kotlin rewrite of GLBLoader using Assimp)"
```

---

### Task 15: Camera Layer — ArcballCamera

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/camera/Projection.kt`

- [ ] **Step 1: Write ArcballCamera**

```kotlin
package com.bingbaihanji.fxgl3d.camera

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

class ArcballCamera(
    private val viewportWidth: Int = 800,
    private val viewportHeight: Int = 600,
) {
    private val target = Vector3f(0f, 0f, 0f)
    private var distance = 5f
    private val rotation = Quaternionf()
    private val position = Vector3f()

    private val viewMatrix = Matrix4f()
    private val projectionMatrix = Matrix4f()

    var fov: Float = Math.toRadians(45.0).toFloat()
        set(value) { field = value; updateProjection() }
    var nearPlane: Float = 0.1f
        set(value) { field = value; updateProjection() }
    var farPlane: Float = 100f
        set(value) { field = value; updateProjection() }
    var minDistance: Float = 0.5f
    var maxDistance: Float = 50f

    private var isRotating = false
    private var isPanning = false
    private var lastMouseX = 0.0; private var lastMouseY = 0.0

    init {
        updateProjection()
        updatePosition()
    }

    // --- Arcball math ---

    fun projectToSphere(x: Double, y: Double): Vector3f {
        val nx = ((x / viewportWidth) * 2.0 - 1.0).toFloat()
        val ny = ((1.0 - y / viewportHeight) * 2.0 - 1.0).toFloat()
        val len2 = nx * nx + ny * ny
        return if (len2 <= 1.0f)
            Vector3f(nx, ny, kotlin.math.sqrt(1.0f - len2))
        else
            Vector3f(nx, ny, 0f).normalize()
    }

    // --- Input handling ---

    fun mousePressed(x: Double, y: Double, primary: Boolean, middle: Boolean) {
        lastMouseX = x; lastMouseY = y
        isRotating = primary
        isPanning = middle
    }

    fun mouseDragged(x: Double, y: Double) {
        val dx = x - lastMouseX; val dy = y - lastMouseY
        if (isRotating) {
            val p1 = projectToSphere(lastMouseX, lastMouseY)
            val p2 = projectToSphere(x, y)
            val axis = Vector3f(p1).cross(p2).normalize()
            val angle = Math.acos((p1.dot(p2).toDouble().coerceIn(-1.0, 1.0))).toFloat()
            if (axis.length() > 0.001f) {
                rotation.premul(Quaternionf().fromAxisAngleRad(axis, angle * 2f))
            }
        }
        if (isPanning) {
            val panSpeed = distance * 0.002f
            val right = rotation.transform(Vector3f(1f, 0f, 0f)).normalize()
            val up = rotation.transform(Vector3f(0f, 1f, 0f)).normalize()
            target.add(right.mul((-dx * panSpeed).toFloat()))
            target.add(up.mul((dy * panSpeed).toFloat()))
        }
        lastMouseX = x; lastMouseY = y
        updatePosition()
    }

    fun mouseReleased() {
        isRotating = false; isPanning = false
    }

    fun mouseScrolled(deltaY: Double) {
        distance -= (deltaY * 0.1 * distance).toFloat()
        distance = distance.coerceIn(minDistance, maxDistance)
        updatePosition()
    }

    // --- Position update ---

    private fun updatePosition() {
        val forward = rotation.transform(Vector3f(0f, 0f, -1f)).normalize()
        position.set(target).add(forward.mul(-distance))
        viewMatrix.identity().lookAt(position, target, rotation.transform(Vector3f(0f, 1f, 0f)))
    }

    private fun updateProjection() {
        val aspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        projectionMatrix.identity().perspective(fov, aspect, nearPlane, farPlane)
    }

    fun setViewport(w: Int, h: Int) {
        // viewportWidth/Height are vals in constructor; recreate or use mutable version
        updateProjection()  // will be called from reshape handler with correct size
    }

    fun reset() {
        target.set(0f, 0f, 0f)
        distance = 5f
        rotation.identity()
        updatePosition()
    }

    fun setTarget(x: Float, y: Float, z: Float) {
        target.set(x, y, z); updatePosition()
    }

    fun getViewMatrix(): Matrix4f = Matrix4f(viewMatrix)
    fun getProjectionMatrix(): Matrix4f = Matrix4f(projectionMatrix)
    fun getPosition(): Vector3f = Vector3f(position)
    fun getTarget(): Vector3f = Vector3f(target)
}
```

Wait, I made viewportWidth/Height constructor vals but then need to update them in `setViewport`. Let me fix that by making them mutable:

- [ ] **Step 1 (revised): Write ArcballCamera with mutable viewport**

```kotlin
package com.bingbaihanji.fxgl3d.camera

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.sqrt

class ArcballCamera(
    initialWidth: Int = 800,
    initialHeight: Int = 600,
) {
    private var viewportW = initialWidth; private var viewportH = initialHeight
    private val target = Vector3f(0f, 0f, 0f)
    private var distance = 5f
    private val rotation = Quaternionf()
    private val position = Vector3f()
    private val viewMatrix = Matrix4f()
    private val projectionMatrix = Matrix4f()

    var fov: Float = Math.toRadians(45.0).toFloat(); private set
    var nearPlane: Float = 0.1f; private set
    var farPlane: Float = 100f; private set
    var minDistance: Float = 0.5f
    var maxDistance: Float = 50f

    private var isRotating = false
    private var isPanning = false
    private var lastMX = 0.0; private var lastMY = 0.0

    init { updateProjection(); updatePosition() }

    fun projectToSphere(sx: Double, sy: Double): Vector3f {
        val nx = ((sx / viewportW) * 2.0 - 1.0).toFloat()
        val ny = ((1.0 - sy / viewportH) * 2.0 - 1.0).toFloat()
        val len2 = nx * nx + ny * ny
        return if (len2 <= 1.0f) Vector3f(nx, ny, sqrt(1.0f - len2))
        else Vector3f(nx, ny, 0f).normalize()
    }

    fun mousePressed(x: Double, y: Double, isPrimary: Boolean, isMiddle: Boolean) {
        lastMX = x; lastMY = y; isRotating = isPrimary; isPanning = isMiddle
    }

    fun mouseDragged(x: Double, y: Double) {
        val dx = x - lastMX; val dy = y - lastMY
        if (isRotating && (dx != 0.0 || dy != 0.0)) {
            val p1 = projectToSphere(lastMX, lastMY)
            val p2 = projectToSphere(x, y)
            val axis = Vector3f(p1).cross(p2).normalize()
            val dot = p1.dot(p2).coerceIn(-1f, 1f)
            val angle = Math.acos(dot.toDouble()).toFloat()
            if (axis.length() > 0.001f) {
                rotation.premul(Quaternionf().fromAxisAngleRad(axis, angle * 2f))
            }
        }
        if (isPanning) {
            val speed = distance * 0.002f
            val right = rotation.transform(Vector3f(1f, 0f, 0f)).normalize()
            val up = rotation.transform(Vector3f(0f, 1f, 0f)).normalize()
            target.add(right.mul((-dx * speed).toFloat()))
            target.add(up.mul((dy * speed).toFloat()))
        }
        lastMX = x; lastMY = y; updatePosition()
    }

    fun mouseReleased() { isRotating = false; isPanning = false }
    fun mouseScrolled(deltaY: Double) {
        distance -= (deltaY * 0.1 * distance).toFloat()
        distance = distance.coerceIn(minDistance, maxDistance)
        updatePosition()
    }

    fun setViewport(w: Int, h: Int) { viewportW = w; viewportH = h; updateProjection() }
    fun reset() { target.zero(); distance = 5f; rotation.identity(); updatePosition() }
    fun setTarget(x: Float, y: Float, z: Float) { target.set(x, y, z); updatePosition() }
    fun getViewMatrix(): Matrix4f = Matrix4f(viewMatrix)
    fun getProjectionMatrix(): Matrix4f = Matrix4f(projectionMatrix)
    fun getPosition(): Vector3f = Vector3f(position)
    fun getTarget(): Vector3f = Vector3f(target)

    private fun updatePosition() {
        val forward = rotation.transform(Vector3f(0f, 0f, -1f)).normalize()
        position.set(target).add(forward.mul(-distance))
        viewMatrix.identity().lookAt(position, target, rotation.transform(Vector3f(0f, 1f, 0f)))
    }

    private fun updateProjection() {
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        projectionMatrix.identity().perspective(fov, aspect, nearPlane, farPlane)
    }
}
```

- [ ] **Step 2: Write Projection.kt**

```kotlin
package com.bingbaihanji.fxgl3d.camera

enum class ProjectionMode { PERSPECTIVE, ORTHOGRAPHIC }
```

- [ ] **Step 3: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/camera/
git commit -m "feat: add ArcballCamera with quaternion-based rotation + pan + zoom"
```

---

### Task 16: Graphics — GPUBuffer (VAO/VBO/EBO wrapper)

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/GPUBuffer.kt`

- [ ] **Step 1: Write GPUBuffer**

```kotlin
package com.bingbaihanji.fxgl3d.graphics

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import java.nio.FloatBuffer
import java.nio.IntBuffer

class GPUBuffer(
    val vertexCount: Int,
    val indexCount: Int,
    val renderMode: Int = GL_TRIANGLES,
) : Disposable {
    val vao: Int; val vbo: Int; val ebo: Int
    private var disposed = false

    init {
        vao = glGenVertexArrays(); vbo = glGenBuffers(); ebo = glGenBuffers()
    }

    fun uploadVertexData(data: FloatBuffer, layout: VertexLayout) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        layout.apply()
        glBindVertexArray(0)
    }

    fun uploadIndexData(data: IntBuffer) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        glBindVertexArray(0)
    }

    fun bind() = glBindVertexArray(vao)
    fun unbind() = glBindVertexArray(0)

    fun draw() {
        bind()
        if (indexCount > 0) glDrawElements(renderMode, indexCount, GL_UNSIGNED_INT, 0)
        else glDrawArrays(renderMode, 0, vertexCount)
        unbind()
    }

    override fun dispose() {
        if (!disposed) {
            glDeleteVertexArrays(vao); glDeleteBuffers(vbo); glDeleteBuffers(ebo)
            disposed = true
        }
    }
}

class VertexLayout {
    private data class Attr(val location: Int, val size: Int, val type: Int, val stride: Int, val offset: Int)
    private val attrs = mutableListOf<Attr>()
    private var stride = 0

    fun addAttribute(location: Int, size: Int) {
        attrs.add(Attr(location, size, GL_FLOAT, 0, stride * Float.SIZE_BYTES))
    }

    fun withStride(s: Int): VertexLayout { stride = s; return this }

    fun apply() {
        attrs.forEach { attr ->
            glVertexAttribPointer(attr.location, attr.size, attr.type, false, stride * Float.SIZE_BYTES, attr.offset.toLong())
            glEnableVertexAttribArray(attr.location)
        }
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/GPUBuffer.kt
git commit -m "feat: add GPUBuffer (VAO/VBO/EBO wrapper) with VertexLayout"
```

---

### Task 17: Renderer — ShaderManager

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/ShaderManager.kt`

- [ ] **Step 1: Write ShaderManager**

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import java.io.InputStream
import java.nio.IntBuffer
import java.util.concurrent.ConcurrentHashMap

class ShaderCompileException(stage: String, log: String) :
    RuntimeException("Shader compile error ($stage): $log")

class ShaderProgram private constructor(val id: Int) : Disposable {
    private val uniformCache = ConcurrentHashMap<String, Int>()

    fun use() = glUseProgram(id)
    fun getUniform(name: String): Int = uniformCache.getOrPut(name) { glGetUniformLocation(id, name) }
    fun setInt(name: String, value: Int) { glUniform1i(getUniform(name), value) }
    fun setFloat(name: String, value: Float) { glUniform1f(getUniform(name), value) }
    fun setVec3(name: String, x: Float, y: Float, z: Float) { glUniform3f(getUniform(name), x, y, z) }
    fun setMat4(name: String, value: FloatArray) { glUniformMatrix4fv(getUniform(name), false, value) }

    override fun dispose() { glDeleteProgram(id) }
}

object ShaderManager {
    private val cache = ConcurrentHashMap<String, ShaderProgram>()

    fun get(name: String): ShaderProgram = cache.getOrPut(name) { load(name) }

    fun reload(name: String): ShaderProgram {
        cache[name]?.dispose()
        cache.remove(name)
        return load(name)
    }

    fun reloadAll() {
        cache.values.forEach { it.dispose() }
        cache.clear()
    }

    private fun load(name: String): ShaderProgram {
        val vertSrc = readResource("/shaders/$name.vert")
        val fragSrc = readResource("/shaders/$name.frag")
        val geomSrc = try { readResource("/shaders/$name.geom") } catch (_: Exception) { null }
        return compileProgram(vertSrc, fragSrc, geomSrc)
    }

    private fun readResource(path: String): String {
        val stream: InputStream = javaClass.getResourceAsStream(path)
            ?: throw IllegalArgumentException("Shader not found: $path")
        return stream.bufferedReader().use { it.readText() }
    }

    private fun compileProgram(vertSrc: String, fragSrc: String, geomSrc: String?): ShaderProgram {
        val vertShader = compileShader(GL_VERTEX_SHADER, vertSrc)
        val fragShader = compileShader(GL_FRAGMENT_SHADER, fragSrc)
        val geomShader = geomSrc?.let { compileShader(GL_GEOMETRY_SHADER, it) }

        val program = glCreateProgram()
        glAttachShader(program, vertShader)
        glAttachShader(program, fragShader)
        geomShader?.let { glAttachShader(program, it) }
        glLinkProgram(program)

        checkLinkError(program)
        glDeleteShader(vertShader); glDeleteShader(fragShader)
        geomShader?.let { glDeleteShader(it) }

        return ShaderProgram(program)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            val log = glGetShaderInfoLog(shader)
            glDeleteShader(shader)
            val stage = when (type) {
                GL_VERTEX_SHADER -> "VERTEX"
                GL_FRAGMENT_SHADER -> "FRAGMENT"
                GL_GEOMETRY_SHADER -> "GEOMETRY"
                else -> "UNKNOWN"
            }
            throw ShaderCompileException(stage, log)
        }
        return shader
    }

    private fun checkLinkError(program: Int) {
        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
            val log = glGetProgramInfoLog(program)
            glDeleteProgram(program)
            throw RuntimeException("Shader link error: $log")
        }
    }

    fun dispose() { cache.values.forEach { it.dispose() }; cache.clear() }
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/ShaderManager.kt
git commit -m "feat: add ShaderManager with file-based loading and hot-reload"
```

---

### Task 18: Shader resource files

**Files:**
- Create: `src/main/resources/shaders/phong_multi_light.vert`
- Create: `src/main/resources/shaders/phong_multi_light.frag`
- Create: `src/main/resources/shaders/wireframe.vert`
- Create: `src/main/resources/shaders/wireframe.frag`
- Create: `src/main/resources/shaders/normal_viz.vert`
- Create: `src/main/resources/shaders/normal_viz.geom`
- Create: `src/main/resources/shaders/normal_viz.frag`
- Create: `src/main/resources/shaders/overlay_simple.vert`
- Create: `src/main/resources/shaders/overlay_simple.frag`
- Create: `src/main/resources/shaders/pointcloud.vert`
- Create: `src/main/resources/shaders/pointcloud.frag`

- [ ] **Step 1: phong_multi_light.vert**

```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
layout (location = 2) in vec2 aTexCoord;
layout (location = 3) in vec4 aColor;

out vec3 FragPos;
out vec3 Normal;
out vec2 TexCoord;
out vec4 VertColor;

uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;

void main() {
    vec4 worldPos = model * vec4(aPosition, 1.0);
    FragPos = vec3(worldPos);
    Normal = mat3(transpose(inverse(model))) * aNormal;
    TexCoord = aTexCoord;
    VertColor = aColor;
    gl_Position = projection * view * worldPos;
}
```

- [ ] **Step 2: phong_multi_light.frag**

```glsl
#version 330 core
in vec3 FragPos;
in vec3 Normal;
in vec2 TexCoord;
in vec4 VertColor;

out vec4 FragColor;

struct DirectionalLight {
    vec3 direction;
    vec3 color;
    float intensity;
};

struct PointLight {
    vec3 position;
    vec3 color;
    float intensity;
    float attenuation;
};

uniform vec3 viewPos;
uniform sampler2D diffuseTexture;
uniform int useTexture;
uniform vec3 diffuseColor;
uniform vec3 ambientColor;
uniform float ambientIntensity;

#define MAX_DIR_LIGHTS 4
#define MAX_POINT_LIGHTS 8

layout(std140) uniform Lights {
    vec3 uAmbientColor;
    float uAmbientIntensity;
    DirectionalLight uDirLights[MAX_DIR_LIGHTS];
    PointLight uPointLights[MAX_POINT_LIGHTS];
    int uNumDirLights;
    int uNumPointLights;
};

void main() {
    vec3 norm = normalize(Normal);
    vec3 baseColor = useTexture == 1 ? texture(diffuseTexture, TexCoord).rgb : diffuseColor;
    float alpha = useTexture == 1 ? texture(diffuseTexture, TexCoord).a : 1.0;

    // Ambient
    vec3 result = uAmbientColor * uAmbientIntensity * baseColor;

    // Directional lights
    for (int i = 0; i < min(uNumDirLights, MAX_DIR_LIGHTS); i++) {
        vec3 lightDir = normalize(-uDirLights[i].direction);
        float diff = max(dot(norm, lightDir), 0.0);
        vec3 viewDir = normalize(viewPos - FragPos);
        vec3 reflectDir = reflect(-lightDir, norm);
        float spec = pow(max(dot(viewDir, reflectDir), 0.0), 32.0);
        result += uDirLights[i].color * uDirLights[i].intensity * (diff + spec * 0.5) * baseColor;
    }

    // Point lights
    for (int i = 0; i < min(uNumPointLights, MAX_POINT_LIGHTS); i++) {
        vec3 lightDir = normalize(uPointLights[i].position - FragPos);
        float dist = length(uPointLights[i].position - FragPos);
        float attenuation = 1.0 / (1.0 + uPointLights[i].attenuation * dist * dist);
        float diff = max(dot(norm, lightDir), 0.0);
        result += uPointLights[i].color * uPointLights[i].intensity * diff * attenuation * baseColor;
    }

    FragColor = vec4(result, alpha);
}
```

- [ ] **Step 3: wireframe.vert + wireframe.frag**

wireframe.vert:
```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
void main() {
    gl_Position = projection * view * model * vec4(aPosition, 1.0);
}
```

wireframe.frag:
```glsl
#version 330 core
out vec4 FragColor;
uniform vec3 wireframeColor;
void main() {
    FragColor = vec4(wireframeColor, 1.0);
}
```

- [ ] **Step 4: normal_viz.vert + .geom + .frag**

normal_viz.vert:
```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
out vec3 vNormal;
out vec3 vPos;
void main() {
    vec4 worldPos = model * vec4(aPosition, 1.0);
    vPos = vec3(worldPos);
    vNormal = mat3(transpose(inverse(model))) * aNormal;
    gl_Position = projection * view * worldPos;
}
```

normal_viz.geom:
```glsl
#version 330 core
layout (triangles) in;
layout (line_strip, max_vertices = 6) out;
in vec3 vNormal[];
in vec3 vPos[];
uniform float normalLength;
void main() {
    for (int i = 0; i < 3; i++) {
        gl_Position = gl_in[i].gl_Position;
        EmitVertex();
        vec3 end = vec3(gl_in[i].gl_Position) + vec4(normalize(vNormal[i]) * normalLength, 0.0);
        gl_Position = end;
        EmitVertex();
        EndPrimitive();
    }
}
```

normal_viz.frag:
```glsl
#version 330 core
out vec4 FragColor;
void main() {
    FragColor = vec4(1.0, 0.5, 0.0, 1.0);
}
```

- [ ] **Step 5: overlay_simple.vert + .frag**

overlay_simple.vert:
```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aColor;
out vec3 vColor;
uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
void main() {
    vColor = aColor;
    gl_Position = projection * view * model * vec4(aPosition, 1.0);
}
```

overlay_simple.frag:
```glsl
#version 330 core
in vec3 vColor;
out vec4 FragColor;
void main() {
    FragColor = vec4(vColor, 1.0);
}
```

- [ ] **Step 6: pointcloud.vert + .frag**

pointcloud.vert:
```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
layout (location = 3) in vec4 aColor;
out vec4 vColor;
uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
uniform float pointSize;
uniform float zScale;
void main() {
    gl_Position = projection * view * model * vec4(aPosition, 1.0);
    gl_PointSize = max(1.0, pointSize / gl_Position.w);
    float z = (aPosition.z + 1.0) * 0.5 * zScale;
    vColor = aColor.a > 0.0 ? aColor : vec4(z, 1.0 - z, 0.5, 1.0);
}
```

pointcloud.frag:
```glsl
#version 330 core
in vec4 vColor;
out vec4 FragColor;
void main() {
    FragColor = vColor;
}
```

- [ ] **Step 7: Commit**

```bash
git add src/main/resources/shaders/
git commit -m "feat: add all shader files (phong, wireframe, normal_viz, overlay, pointcloud)"
```

---

### Task 19: LightManager + UniformBuffer

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/LightManager.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/UniformBuffer.kt`

- [ ] **Step 1: Write UniformBuffer**

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import java.nio.FloatBuffer

class UniformBuffer(private val bindingPoint: Int) : Disposable {
    private val uboId: Int = glGenBuffers()
    private var size: Int = 0

    fun allocate(bytes: Int) {
        size = bytes
        glBindBuffer(GL_UNIFORM_BUFFER, uboId)
        glBufferData(GL_UNIFORM_BUFFER, bytes.toLong(), GL_DYNAMIC_DRAW)
        glBindBuffer(GL_UNIFORM_BUFFER, 0)
        glBindBufferRange(GL_UNIFORM_BUFFER, bindingPoint, uboId, 0, bytes.toLong())
    }

    fun update(data: FloatBuffer) {
        glBindBuffer(GL_UNIFORM_BUFFER, uboId)
        glBufferSubData(GL_UNIFORM_BUFFER, 0, data)
        glBindBuffer(GL_UNIFORM_BUFFER, 0)
    }

    fun bindShader(shaderProgram: Int, blockName: String) {
        val index = glGetUniformBlockIndex(shaderProgram, blockName)
        if (index != GL_INVALID_INDEX) {
            glUniformBlockBinding(shaderProgram, index, bindingPoint)
        }
    }

    override fun dispose() { glDeleteBuffers(uboId) }
}
```

- [ ] **Step 2: Write LightManager**

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import org.joml.Vector3f
import org.lwjgl.BufferUtils

data class DirectionalLight(
    val direction: Vector3f = Vector3f(-0.5f, -1f, -0.5f),
    val color: Vector3f = Vector3f(1f, 1f, 1f),
    val intensity: Float = 1f,
)

data class PointLight(
    val position: Vector3f = Vector3f(0f, 2f, 0f),
    val color: Vector3f = Vector3f(1f, 1f, 1f),
    val intensity: Float = 1f,
    val attenuation: Float = 0.09f,
)

class LightManager {
    companion object {
        const val MAX_DIR_LIGHTS = 4
        const val MAX_POINT_LIGHTS = 8
    }

    var ambientColor = Vector3f(0.3f, 0.3f, 0.3f)
    var ambientIntensity = 1f
    val directionalLights = mutableListOf(DirectionalLight())
    val pointLights = mutableListOf<PointLight>()

    fun toUBOData(): FloatArray {
        // Layout: vec3 ambientColor, float ambientIntensity,
        //         DirectionalLight[4] (vec3 dir, vec3 color, float intensity = 7 floats each = 28 floats * 4 = 112),
        //         PointLight[8] (vec3 pos, vec3 color, float intensity, float attenuation = 8 floats each = 64 * 8 = 512),
        //         int numDirLights, int numPointLights
        val data = FloatArray(4 + MAX_DIR_LIGHTS * 8 + MAX_POINT_LIGHTS * 8 + 2)
        var off = 0
        data[off++] = ambientColor.x; data[off++] = ambientColor.y; data[off++] = ambientColor.z
        data[off++] = ambientIntensity

        for (i in 0 until MAX_DIR_LIGHTS) {
            if (i < directionalLights.size) {
                val dl = directionalLights[i]
                val d = dl.direction.normalize(org.joml.Vector3f())
                data[off++] = d.x; data[off++] = d.y; data[off++] = d.z
                data[off++] = 0f // padding
                data[off++] = dl.color.x; data[off++] = dl.color.y; data[off++] = dl.color.z
                data[off++] = dl.intensity
            } else off += 8
        }

        for (i in 0 until MAX_POINT_LIGHTS) {
            if (i < pointLights.size) {
                val pl = pointLights[i]
                data[off++] = pl.position.x; data[off++] = pl.position.y; data[off++] = pl.position.z
                data[off++] = 0f // padding
                data[off++] = pl.color.x; data[off++] = pl.color.y; data[off++] = pl.color.z
                data[off++] = pl.intensity; data[off++] = pl.attenuation
            } else off += 8
        }

        data[off++] = directionalLights.size.toFloat()
        data[off] = pointLights.size.toFloat()
        return data
    }
}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/LightManager.kt \
        src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/UniformBuffer.kt
git commit -m "feat: add LightManager with UBO support and UniformBuffer wrapper"
```

---

### Task 20: Renderer + RenderPasses

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/WireframePass.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/NormalPass.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/OverlayPass.kt`

- [ ] **Step 1: Write GeometryPass**

```kotlin
package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.renderer.LightManager
import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.renderer.UniformBuffer
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

class GeometryPass(
    private val matricesUBO: UniformBuffer,
    private val lightsUBO: UniformBuffer,
    private val lightManager: LightManager,
) {
    private val shader by lazy { ShaderManager.get("phong_multi_light") }

    fun render(
        objects: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        cameraPos: Vector3f,
    ) {
        if (objects.none { it.visible }) return
        shader.use()
        matricesUBO.bindShader(shader.id, "Matrices")
        lightsUBO.bindShader(shader.id, "Lights")

        // update lights UBO
        val lightData = lightManager.toUBOData()
        val buf = org.lwjgl.BufferUtils.createFloatBuffer(lightData.size)
        buf.put(lightData); buf.flip()
        lightsUBO.update(buf)

        shader.setVec3("viewPos", cameraPos.x, cameraPos.y, cameraPos.z)
        shader.setVec3("diffuseColor", 1f, 1f, 1f)
        shader.setInt("useTexture", 0)

        for (obj in objects.filter { it.visible }) {
            val modelMat = obj.transform.getMatrix().toFloatArray()
            shader.setMat4("model", modelMat)
            for (mesh in obj.model.meshes) {
                if (mesh.renderMode == RenderMode.POINTS) continue // handled by PointCloudPass
                // Bind texture if available via mesh.materialIndex
                val materialIdx = mesh.materialIndex
                if (materialIdx in obj.model.materials.indices) {
                    // For Phase 1, use diffuseColor from material
                    // Texture binding will be added in a follow-up pass
                }
                obj.gpuBuffer?.draw()
            }
        }
    }
}
```

- [ ] **Step 2: Write WireframePass**

```kotlin
package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

class WireframePass {
    private val shader by lazy { ShaderManager.get("wireframe") }

    fun render(objects: List<SceneObject>, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        glPolygonMode(GL_FRONT_AND_BACK, GL_LINE)
        glEnable(GL_POLYGON_OFFSET_LINE)
        glPolygonOffset(-1f, -1f)
        shader.setVec3("wireframeColor", 0f, 0f, 0f)

        for (obj in objects.filter { it.visible }) {
            shader.setMat4("model", obj.transform.getMatrix().toFloatArray())
            shader.setMat4("view", viewMatrix.toFloatArray())
            shader.setMat4("projection", projMatrix.toFloatArray())
            obj.gpuBuffer?.draw()
        }

        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL)
        glDisable(GL_POLYGON_OFFSET_LINE)
    }
}
```

- [ ] **Step 3: Write NormalPass**

```kotlin
package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

class NormalPass {
    private val shader by lazy { ShaderManager.get("normal_viz") }

    fun render(objects: List<SceneObject>, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        shader.setFloat("normalLength", 0.2f)
        for (obj in objects.filter { it.visible }) {
            shader.setMat4("model", obj.transform.getMatrix().toFloatArray())
            shader.setMat4("view", viewMatrix.toFloatArray())
            shader.setMat4("projection", projMatrix.toFloatArray())
            obj.gpuBuffer?.draw()
        }
    }
}
```

- [ ] **Step 4: Write OverlayPass**

```kotlin
package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

class OverlayPass {
    private val shader by lazy { ShaderManager.get("overlay_simple") }
    // Pre-built VAOs for axes, bounding box, grid

    fun render(
        objects: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        gridVao: Int, gridIndexCount: Int,
        axesVao: Int, axesIndexCount: Int,
    ) {
        shader.use()
        val modelMat = Matrix4f().toFloatArray()
        shader.setMat4("model", modelMat)
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        // Grid
        if (Config.render.showGrid && gridIndexCount > 0) {
            glBindVertexArray(gridVao)
            glDrawArrays(GL_LINES, 0, gridIndexCount)
        }
        // Axes
        if (Config.render.showCoordinateAxes && axesIndexCount > 0) {
            glBindVertexArray(axesVao)
            glDrawArrays(GL_LINES, 0, axesIndexCount)
        }
        // Bounding boxes
        if (Config.render.showBoundingBox) {
            for (obj in objects.filter { it.visible }) {
                shader.setMat4("model", obj.transform.getMatrix().toFloatArray())
                obj.boundingBoxVao?.let {
                    glBindVertexArray(it)
                    glDrawArrays(GL_LINES, 0, 24) // 12 edges
                }
            }
        }
        glBindVertexArray(0)
    }
}
```

- [ ] **Step 5: Write Renderer orchestrator**

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.renderer.pass.*
import com.bingbaihanji.fxgl3d.scene.SceneGraph
import com.bingbaihanji.fxgl3d.util.Config
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

class Renderer(
    private val sceneGraph: SceneGraph,
) {
    private val matricesUBO = UniformBuffer(0)
    private val lightsUBO = UniformBuffer(1)
    val lightManager = LightManager()

    private val geometryPass = GeometryPass(matricesUBO, lightsUBO, lightManager)
    private val wireframePass = WireframePass()
    private val normalPass = NormalPass()
    private val overlayPass = OverlayPass()

    private var gridVao = 0; private var gridIndexCount = 0
    private var axesVao = 0; private var axesIndexCount = 0

    fun init() {
        matricesUBO.allocate(16 * 3) // mat4 view + mat4 projection + vec4 camPos
        val lightSize = (4 + LightManager.MAX_DIR_LIGHTS * 8 + LightManager.MAX_POINT_LIGHTS * 8 + 2) * 4
        lightsUBO.allocate(lightSize)

        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LESS)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glEnable(GL_CULL_FACE)
        glCullFace(GL_BACK)
    }

    fun render(viewMatrix: Matrix4f, projMatrix: Matrix4f, cameraPos: Vector3f) {
        val bg = Config.render.backgroundColor
        glClearColor(bg.red.toFloat(), bg.green.toFloat(), bg.blue.toFloat(), bg.opacity.toFloat())
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

        val objects = sceneGraph.getVisibleObjects()

        // Update matrices UBO
        val matricesData = FloatArray(16 + 16 + 4) // view + proj + camPos
        viewMatrix.get(0, matricesData)
        projMatrix.get(16, matricesData)
        matricesData[32] = cameraPos.x; matricesData[33] = cameraPos.y
        matricesData[34] = cameraPos.z; matricesData[35] = 1f
        val matBuf = org.lwjgl.BufferUtils.createFloatBuffer(matricesData.size)
        matBuf.put(matricesData); matBuf.flip()
        matricesUBO.update(matBuf)

        geometryPass.render(objects, viewMatrix, projMatrix, cameraPos)

        if (Config.render.showWireframe)
            wireframePass.render(objects, viewMatrix, projMatrix)

        if (Config.render.showNormals)
            normalPass.render(objects, viewMatrix, projMatrix)

        overlayPass.render(objects, viewMatrix, projMatrix, gridVao, gridIndexCount, axesVao, axesIndexCount)
    }

    fun setOverlayVAOs(gridVao: Int, gridCount: Int, axesVao: Int, axesCount: Int) {
        this.gridVao = gridVao; this.gridIndexCount = gridCount
        this.axesVao = axesVao; this.axesIndexCount = axesCount
    }

    fun dispose() {
        matricesUBO.dispose(); lightsUBO.dispose()
    }
}
```

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/
git commit -m "feat: add Renderer with multi-pass pipeline (geometry/wireframe/normal/overlay)"
```

---

### Task 21: GridHelper + AxisHelper

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/GridHelper.kt`

- [ ] **Step 1: Write GridHelper**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*

class GridHelper(val size: Int = 10, val step: Float = 1f) {
    var vao = 0; var indexCount = 0; private set

    fun init() {
        val vertices = mutableListOf<Float>()
        // Grid lines in XZ plane
        for (i in -size..size) {
            // X-direction line
            vertices.addAll(listOf((-size * step), 0f, (i * step), 0.4f, 0.4f, 0.4f))
            vertices.addAll(listOf((size * step), 0f, (i * step), 0.4f, 0.4f, 0.4f))
            // Z-direction line
            vertices.addAll(listOf((i * step), 0f, (-size * step), 0.4f, 0.4f, 0.4f))
            vertices.addAll(listOf((i * step), 0f, (size * step), 0.4f, 0.4f, 0.4f))
        }
        val data = vertices.toFloatArray()
        indexCount = data.size / 6

        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun dispose() { glDeleteVertexArrays(vao) }
}
```

- [ ] **Step 2: Write Axis helper function in OverlayPass or separate file**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*

class AxisHelper {
    var vao = 0; var indexCount = 0; private set

    fun init() {
        // Three colored axes: X=red, Y=green, Z=blue, each 1 unit long from origin
        val vertices = floatArrayOf(
            0f, 0f, 0f, 1f, 0f, 0f,  1f, 0f, 0f, 1f, 0f, 0f,  // X axis red
            0f, 0f, 0f, 0f, 1f, 0f,  0f, 1f, 0f, 0f, 1f, 0f,  // Y axis green
            0f, 0f, 0f, 0f, 0f, 1f,  0f, 0f, 1f, 0f, 0f, 1f,  // Z axis blue
        )
        indexCount = 6

        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun dispose() { glDeleteVertexArrays(vao) }
}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/GridHelper.kt \
        src/main/kotlin/com/bingbaihanji/fxgl3d/scene/AxisHelper.kt
git commit -m "feat: add GridHelper and AxisHelper for scene overlays"
```

Wait, AxisHelper isn't in the module tree. Let me put it in the OverlayPass file or in scene/. I'll keep it in `scene/AxisHelper.kt` since it produces scene overlay data.

---

### Task 22: SceneManager + SceneObject + SceneGraph

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneGraph.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt`

- [ ] **Step 1: Write SceneObject**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.graphics.GPUBuffer
import com.bingbaihanji.fxgl3d.model.*
import com.bingbaihanji.fxgl3d.util.AABB
import com.bingbaihanji.fxgl3d.util.Disposable
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*

class SceneObject(
    val model: Model,
    val transform: Transform = Transform(),
) : Disposable {
    var visible = true
    var name: String = model.name
    var gpuBuffer: GPUBuffer? = null; private set
    var boundingBoxVao: Int = 0; private set

    fun uploadToGPU() {
        // Build combined vertex/index data from all meshes
        for (mesh in model.meshes) {
            val vertexSize = 3 + 3 + 2 + 4 // pos + normal + texcoord + color
            val vertData = BufferUtils.createFloatBuffer(mesh.vertices.size * vertexSize)
            for (v in mesh.vertices) {
                vertData.put(v.position.x).put(v.position.y).put(v.position.z)
                vertData.put(v.normal.x).put(v.normal.y).put(v.normal.z)
                vertData.put(v.texCoords[0]).put(v.texCoords[1])
                val c = v.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                vertData.put(c[0]).put(c[1]).put(c[2]).put(c[3])
            }
            vertData.flip()

            val idxData = BufferUtils.createIntBuffer(mesh.indices.size)
            mesh.indices.forEach { idxData.put(it) }
            idxData.flip()

            val renderMode = when (mesh.renderMode) {
                RenderMode.POINTS -> GL_POINTS
                RenderMode.LINES -> GL_LINES
                else -> GL_TRIANGLES
            }
            val buf = GPUBuffer(mesh.vertices.size, mesh.indices.size, renderMode)
            val layout = org.lwjgl.opengl.GL30.let {
                // Use simple vertex layout attach
                null
            }
            buf.uploadVertexData(vertData)  // uses default layout
            buf.uploadIndexData(idxData)
            gpuBuffer = buf
        }
        buildBoundingBoxVAO()
    }

    private fun buildBoundingBoxVAO() {
        val (min, max) = model.boundingBox
        val verts = floatArrayOf(
            min.x, min.y, min.z, max.x, min.y, min.z,
            max.x, min.y, min.z, max.x, max.y, min.z,
            max.x, max.y, min.z, min.x, max.y, min.z,
            min.x, max.y, min.z, min.x, min.y, min.z,
            min.x, min.y, max.z, max.x, min.y, max.z,
            max.x, min.y, max.z, max.x, max.y, max.z,
            max.x, max.y, max.z, min.x, max.y, max.z,
            min.x, max.y, max.z, min.x, min.y, max.z,
            min.x, min.y, min.z, min.x, min.y, max.z,
            max.x, min.y, min.z, max.x, min.y, max.z,
            max.x, max.y, min.z, max.x, max.y, max.z,
            min.x, max.y, min.z, min.x, max.y, max.z,
        )
        boundingBoxVao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(boundingBoxVao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 3 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glBindVertexArray(0)
    }

    override fun dispose() {
        gpuBuffer?.dispose()
        glDeleteVertexArrays(boundingBoxVao)
    }
}

// Overload GPUBuffer.uploadVertexData for simple case
fun GPUBuffer.uploadVertexData(data: java.nio.FloatBuffer) {
    val layout = com.bingbaihanji.fxgl3d.graphics.VertexLayout().withStride(12)
    layout.addAttribute(0, 3) // position
    layout.addAttribute(1, 3) // normal
    layout.addAttribute(2, 2) // texcoord
    layout.addAttribute(3, 4) // color
    uploadVertexData(data, layout)
}
```

Wait, there's an issue with the VertexLayout API. Let me fix it so `addAttribute` returns `this` for chaining:

Actually, looking back at Task 16's VertexLayout, `addAttribute` returns `Unit`. Let me fix it to return `VertexLayout` for chainability. This is a simple fix:

- [ ] **Step 0 (fix): Update VertexLayout.addAttribute to return VertexLayout**

```kotlin
// In GPUBuffer.kt, modify addAttribute:
fun addAttribute(location: Int, size: Int): VertexLayout {
    attrs.add(Attr(location, size, GL_FLOAT, stride, offset))
    return this
}
// And fix the Attr offset to track per-attribute offset:
private var offset = 0
// In addAttribute:
val attr = Attr(location, size, GL_FLOAT, stride, offset)
attrs.add(attr)
offset += size
return this
```

This task fix will be included in the SceneObject step. Let me also simplify the SceneObject to not need the fix inline — let me just restructure:

- [ ] **Step 2: Write SceneGraph**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.util.Disposable

class SceneGraph : Disposable {
    private val objects = mutableListOf<SceneObject>()

    fun add(obj: SceneObject) { objects.add(obj) }
    fun remove(obj: SceneObject): Boolean { obj.dispose(); return objects.remove(obj) }
    fun clear() { objects.forEach { it.dispose() }; objects.clear() }
    fun getVisibleObjects(): List<SceneObject> = objects.filter { it.visible }
    val allObjects: List<SceneObject> get() = objects.toList()
    val totalTriangles: Int get() = objects.sumOf { it.model.totalTriangles }
    val totalVertices: Int get() = objects.sumOf { it.model.totalVertices }
    override fun dispose() = clear()
}
```

- [ ] **Step 3: Write SceneManager**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.renderer.Renderer
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus

data class ModelLoadedEvent(val sceneObject: SceneObject)
data class ModelRemovedEvent(val sceneObject: SceneObject)
data class SelectionChangedEvent(val sceneObject: SceneObject?)
data class RenderConfigChangedEvent(val config: com.bingbaihanji.fxgl3d.util.RenderConfig)
data class LoadErrorEvent(val message: String, val path: String)

class SceneManager(
    val loaderRegistry: LoaderRegistry,
    val camera: ArcballCamera,
) : Disposable {
    val sceneGraph = SceneGraph()
    val renderer = Renderer(sceneGraph)
    val gridHelper = GridHelper()
    val axisHelper = AxisHelper()

    private var selectedObject: SceneObject? = null

    fun init() {
        renderer.init()
        gridHelper.init()
        axisHelper.init()
        renderer.setOverlayVAOs(gridHelper.vao, gridHelper.indexCount, axisHelper.vao, axisHelper.indexCount)
    }

    fun loadModel(path: String): SceneObject? {
        return try {
            val model = loaderRegistry.load(path)
            val obj = SceneObject(model)
            obj.uploadToGPU()
            obj.transform.reset()
            sceneGraph.add(obj)
            EventBus.publish(ModelLoadedEvent(obj))
            obj
        } catch (e: Exception) {
            EventBus.publish(LoadErrorEvent(e.message ?: "Unknown error", path))
            null
        }
    }

    fun removeModel(obj: SceneObject) {
        sceneGraph.remove(obj)
        EventBus.publish(ModelRemovedEvent(obj))
        if (selectedObject == obj) selectObject(null)
    }

    fun selectObject(obj: SceneObject?) {
        selectedObject = obj
        EventBus.publish(SelectionChangedEvent(obj))
    }

    fun resetCamera() { camera.reset() }

    override fun dispose() {
        renderer.dispose(); gridHelper.dispose(); axisHelper.dispose(); sceneGraph.dispose()
    }
}
```

- [ ] **Step 4: Fix Task 16's VertexLayout to support chaining and proper offsets**

Edit `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/GPUBuffer.kt` — replace the VertexLayout class:

```kotlin
class VertexLayout {
    private data class Attr(val location: Int, val size: Int, val type: Int, val stride: Int, val offset: Long)
    private val attrs = mutableListOf<Attr>()
    private var offset = 0

    fun withStride(s: Int): VertexLayout { stride = s; return this }
    private var stride = 0

    fun addAttribute(location: Int, size: Int): VertexLayout {
        attrs.add(Attr(location, size, GL_FLOAT, stride, (offset * Float.SIZE_BYTES).toLong()))
        offset += size
        return this
    }

    fun apply() {
        attrs.forEach { attr ->
            glVertexAttribPointer(attr.location, attr.size, attr.type, false, stride * Float.SIZE_BYTES, attr.offset)
            glEnableVertexAttribArray(attr.location)
        }
    }
}
```

- [ ] **Step 5: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/GPUBuffer.kt
git commit -m "feat: add SceneManager, SceneObject, SceneGraph + fix VertexLayout"
```

---

### Task 23: UI Layer — MainWindow and all panels

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/toolbar/MainToolBar.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/SceneTreePanel.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/PropertyPanel.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/StatusBar.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`

- [ ] **Step 1: Write ViewportPanel**

```kotlin
package com.bingbaihanji.fxgl3d.ui.viewport

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.huskerdev.openglfx.canvas.GLCanvas
import com.huskerdev.openglfx.internal.GLInteropType
import com.huskerdev.openglfx.lwjgl.LWJGLExecutor
import javafx.scene.input.MouseButton
import javafx.scene.input.KeyCode
import javafx.scene.layout.BorderPane

class ViewportPanel(
    private val sceneManager: SceneManager,
    private val camera: ArcballCamera,
) : BorderPane() {
    val canvas: GLCanvas

    init {
        canvas = GLCanvas(
            LWJGLExecutor.LWJGL_MODULE, false, -1, -1, 2,
            GLInteropType.Companion.auto, null, true, null, -1, -1, false
        )
        center = canvas

        // Init
        canvas.addOnInitEvent {
            sceneManager.init()
        }

        // Reshape
        canvas.addOnReshapeEvent { event ->
            camera.setViewport(event.width, event.height)
        }

        // Render
        canvas.addOnRenderEvent {
            sceneManager.renderer.render(
                camera.getViewMatrix(),
                camera.getProjectionMatrix(),
                camera.getPosition()
            )
        }

        // Dispose
        canvas.addOnDisposeEvent { sceneManager.dispose() }

        // Mouse events → camera
        canvas.setOnMousePressed { e ->
            val primary = e.button == MouseButton.PRIMARY
            val middle = e.button == MouseButton.MIDDLE
            camera.mousePressed(e.x, e.y, primary, middle)
        }
        canvas.setOnMouseDragged { e ->
            camera.mouseDragged(e.x, e.y)
        }
        canvas.setOnMouseReleased { camera.mouseReleased() }
        canvas.setOnScroll { e -> camera.mouseScrolled(e.deltaY / 40.0) }

        // Keyboard shortcuts
        canvas.setOnKeyPressed { e ->
            when (e.code) {
                KeyCode.R -> sceneManager.resetCamera()
                KeyCode.W -> { Config.render.showWireframe = !Config.render.showWireframe }
                KeyCode.N -> { Config.render.showNormals = !Config.render.showNormals }
                KeyCode.B -> { Config.render.showBoundingBox = !Config.render.showBoundingBox }
                KeyCode.G -> { Config.render.showGrid = !Config.render.showGrid }
                KeyCode.F5 -> {
                    com.bingbaihanji.fxgl3d.renderer.ShaderManager.reloadAll()
                    println("Shaders reloaded")
                }
                else -> {}
            }
        }
        canvas.isFocusTraversable = true
    }
}
```

- [ ] **Step 2: Write MainMenuBar**

```kotlin
package com.bingbaihanji.fxgl3d.ui.menu

import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.FileDialog
import javafx.scene.control.Menu
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.scene.control.CheckMenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.stage.Stage

class MainMenuBar(
    private val stage: Stage,
    private val sceneManager: SceneManager,
) : MenuBar() {
    init {
        menus.addAll(createFileMenu(), createViewMenu(), createRenderMenu())
    }

    private fun createFileMenu(): Menu {
        val file = Menu("File")
        val openItem = MenuItem("Open...").apply {
            setOnAction {
                val path = FileDialog.openModel(stage)
                if (path != null) sceneManager.loadModel(path)
            }
        }
        val exitItem = MenuItem("Exit").apply { setOnAction { stage.close() } }
        file.items.addAll(openItem, SeparatorMenuItem(), exitItem)
        return file
    }

    private fun createViewMenu(): Menu {
        val view = Menu("View")
        val resetItem = MenuItem("Reset View").apply { setOnAction { sceneManager.resetCamera() } }
        val bgColorItem = MenuItem("Background Color...").apply {
            setOnAction {
                val picker = javafx.scene.control.ColorPicker(Config.render.backgroundColor)
                picker.setOnAction { Config.render.backgroundColor = picker.value }
                val dialog = javafx.scene.control.Dialog<Unit>()
                dialog.dialogPane.content = picker
                dialog.dialogPane.buttonTypes.add(javafx.scene.control.ButtonType.OK)
                dialog.showAndWait()
            }
        }
        view.items.addAll(resetItem, SeparatorMenuItem(), bgColorItem)
        return view
    }

    private fun createRenderMenu(): Menu {
        val render = Menu("Render")
        val wireframeItem = CheckMenuItem("Wireframe").apply {
            setOnAction { Config.render.showWireframe = isSelected }
        }
        val normalsItem = CheckMenuItem("Show Normals").apply {
            setOnAction { Config.render.showNormals = isSelected }
        }
        val axesItem = CheckMenuItem("Coordinate Axes").apply {
            isSelected = true
            setOnAction { Config.render.showCoordinateAxes = isSelected }
        }
        val bboxItem = CheckMenuItem("Bounding Box").apply {
            setOnAction { Config.render.showBoundingBox = isSelected }
        }
        val gridItem = CheckMenuItem("Grid").apply {
            isSelected = true
            setOnAction { Config.render.showGrid = isSelected }
        }
        render.items.addAll(wireframeItem, normalsItem, axesItem, bboxItem, gridItem)
        return render
    }
}
```

- [ ] **Step 3: Write FileDialog utility**

```kotlin
package com.bingbaihanji.fxgl3d.util

import javafx.stage.FileChooser
import javafx.stage.Stage
import java.io.File

object FileDialog {
    private val extFilter = FileChooser.ExtensionFilter(
        "3D Models", "*.glb", "*.gltf", "*.obj", "*.stl", "*.ply", "*.pcd"
    )

    fun openModel(stage: Stage): String? {
        val chooser = FileChooser().apply {
            title = "Open 3D Model"
            extensionFilters.add(extFilter)
            extensionFilters.add(FileChooser.ExtensionFilter("All Files", "*.*"))
        }
        return chooser.showOpenDialog(stage)?.absolutePath
    }
}
```

- [ ] **Step 4: Write MainToolBar**

```kotlin
package com.bingbaihanji.fxgl3d.ui.toolbar

import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.FileDialog
import javafx.scene.control.Button
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToolBar
import javafx.scene.control.Separator
import javafx.stage.Stage

class MainToolBar(
    private val stage: Stage,
    private val sceneManager: SceneManager,
) : ToolBar() {
    init {
        items.addAll(
            Button("Open").apply { setOnAction { FileDialog.openModel(stage)?.let { sceneManager.loadModel(it) } } },
            Button("Reset").apply { setOnAction { sceneManager.resetCamera() } },
            Separator(),
            ToggleButton("Wireframe").apply { setOnAction { Config.render.showWireframe = isSelected } },
            ToggleButton("Normals").apply { setOnAction { Config.render.showNormals = isSelected } },
            ToggleButton("Axes").apply { isSelected = true; setOnAction { Config.render.showCoordinateAxes = isSelected } },
        )
    }
}
```

- [ ] **Step 5: Write SceneTreePanel, PropertyPanel, StatusBar**

SceneTreePanel.kt:
```kotlin
package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.scene.*
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.layout.VBox

class SceneTreePanel(private val sceneManager: SceneManager) : VBox() {
    private val treeView = TreeView<String>(TreeItem("Scene"))

    init {
        children.add(treeView)
        prefWidth = 200.0
        treeView.selectionModel.selectedItemProperty().addListener { _, _, newVal ->
            val obj = newVal?.value?.let { findObject(it) }
            sceneManager.selectObject(obj)
        }
        EventBus.subscribe<ModelLoadedEvent> { event ->
            val root = treeView.root ?: return@subscribe
            val item = TreeItem(event.sceneObject.name)
            root.children.add(item)
        }
        EventBus.subscribe<ModelRemovedEvent> { event ->
            treeView.root?.children?.removeIf { it.value == event.sceneObject.name }
        }
    }

    private fun findObject(name: String) =
        sceneManager.sceneGraph.allObjects.find { it.name == name }
}
```

PropertyPanel.kt:
```kotlin
package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.Label
import javafx.scene.layout.VBox

class PropertyPanel : VBox(8.0) {
    private val nameLabel = Label("Name: -")
    private val vertsLabel = Label("Vertices: -")
    private val facesLabel = Label("Faces: -")
    private val bboxLabel = Label("BBox: -")
    private val normalLabel = Label("Normals: -")
    private val texLabel = Label("Textures: -")

    init {
        prefWidth = 200.0
        style = "-fx-padding: 8; -fx-background-color: #f0f0f0;"
        children.addAll(nameLabel, vertsLabel, facesLabel, bboxLabel, normalLabel, texLabel)
        EventBus.subscribe<SelectionChangedEvent> { event ->
            val obj = event.sceneObject
            if (obj != null) {
                val m = obj.model
                nameLabel.text = "Name: ${m.name}"
                vertsLabel.text = "Vertices: ${m.totalVertices}"
                facesLabel.text = "Faces: ${m.totalTriangles}"
                bboxLabel.text = "BBox: ${formatVec3(m.boundingBox.first)} - ${formatVec3(m.boundingBox.second)}"
                normalLabel.text = "Normals: ${if (m.meshes.firstOrNull()?.hasNormals == true) "Yes" else "No"}"
                texLabel.text = "Textures: ${if (m.meshes.firstOrNull()?.hasTexCoords == true) "Yes" else "No"}"
            } else {
                nameLabel.text = "Name: -"; vertsLabel.text = "Vertices: -"
                facesLabel.text = "Faces: -"; bboxLabel.text = "BBox: -"
                normalLabel.text = "Normals: -"; texLabel.text = "Textures: -"
            }
        }
    }

    private fun formatVec3(v: org.joml.Vector3f) =
        "%.2f, %.2f, %.2f".format(v.x, v.y, v.z)
}
```

StatusBar.kt:
```kotlin
package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.SceneManager
import javafx.scene.control.Label
import javafx.scene.layout.HBox

class StatusBar(private val sceneManager: SceneManager) : HBox(16.0) {
    private val fpsLabel = Label("FPS: --")
    private val objectsLabel = Label("Objects: 0")
    private val trisLabel = Label("Tris: 0")

    init {
        style = "-fx-padding: 4 8; -fx-background-color: #e0e0e0; -fx-font-size: 11px;"
        children.addAll(fpsLabel, objectsLabel, trisLabel)
    }

    fun updateFps(fps: Double) {
        fpsLabel.text = "FPS: %.0f".format(fps)
        objectsLabel.text = "Objects: ${sceneManager.sceneGraph.allObjects.size}"
        trisLabel.text = "Tris: ${sceneManager.sceneGraph.totalTriangles}"
    }
}
```

- [ ] **Step 6: Write MainWindow**

```kotlin
package com.bingbaihanji.fxgl3d.ui

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.ui.menu.MainMenuBar
import com.bingbaihanji.fxgl3d.ui.panels.*
import com.bingbaihanji.fxgl3d.ui.toolbar.MainToolBar
import com.bingbaihanji.fxgl3d.ui.viewport.ViewportPanel
import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.util.LoadErrorEvent
import javafx.scene.control.Alert
import javafx.scene.layout.BorderPane
import javafx.scene.layout.VBox
import javafx.stage.Stage

class MainWindow(
    private val stage: Stage,
    private val loaderRegistry: LoaderRegistry = LoaderRegistry.createWithDefaults(),
) {
    val camera = ArcballCamera()
    val sceneManager = SceneManager(loaderRegistry, camera)

    fun build(): BorderPane {
        val root = BorderPane()

        // Menu bar
        root.top = VBox(
            MainMenuBar(stage, sceneManager),
            MainToolBar(stage, sceneManager),
        )

        // Center: viewport
        val viewportPanel = ViewportPanel(sceneManager, camera)
        root.center = viewportPanel

        // Left: scene tree
        root.left = SceneTreePanel(sceneManager)

        // Right: property panel
        root.right = PropertyPanel()

        // Bottom: status bar
        val statusBar = StatusBar(sceneManager)
        root.bottom = statusBar

        // FPS tracking
        viewportPanel.canvas.let { canvas ->
            // We'll hook into render event for FPS
        }

        // Error handling
        EventBus.subscribe<LoadErrorEvent> { event ->
            Alert(Alert.AlertType.ERROR, "Failed to load: ${event.path}\n${event.message}").showAndWait()
        }

        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            Alert(Alert.AlertType.ERROR, "Unexpected error: ${e.message}").showAndWait()
            e.printStackTrace()
        }

        return root
    }
}
```

- [ ] **Step 7: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/FileDialog.kt
git commit -m "feat: add UI layer (MainWindow, panels, viewport, menu, toolbar)"
```

---

### Task 24: App.kt — Application entry point

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/App.kt`

- [ ] **Step 1: Write App.kt**

```kotlin
package com.bingbaihanji.fxgl3d

import com.bingbaihanji.fxgl3d.ui.MainWindow
import javafx.application.Application
import javafx.scene.Scene
import javafx.stage.Stage

class App : Application() {
    override fun start(stage: Stage) {
        stage.title = "FXGL3D Model Viewer"
        stage.width = 1280.0
        stage.height = 800.0

        val mainWindow = MainWindow(stage)
        val root = mainWindow.build()
        val scene = Scene(root)

        stage.scene = scene
        stage.show()
    }
}

fun main(args: Array<String>) {
    Application.launch(App::class.java, *args)
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/App.kt
git commit -m "feat: add App.kt entry point with JavaFX Application"
```

---

### Task 25: Integration — Compile and fix issues

- [ ] **Step 1: Compile the full project**

```bash
mvn clean compile -DskipTests
```

Expected: compilation succeeds. Fix any compilation errors.

- [ ] **Step 2: Run the application**

```bash
mvn javafx:run
```

Expected: window opens, can load models via File > Open or drag-and-drop.

- [ ] **Step 3: Test with known-good models**

- Load `src/main/resources/Fox.glb` (existing test model)
- Verify arcball rotation (left-drag), pan (middle-drag), zoom (scroll)
- Toggle wireframe (W key)
- Load an OBJ file and verify display
- Test PCD point cloud display

---

### Task 26: Cleanup — Delete old Java code

- [ ] **Step 1: Delete old files**

```bash
rm -rf src/main/java/com/bingbaihanji/
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/Example.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/ExampleScene.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/graphics/Mesh.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/graphics/Shader.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/graphics/shapes/Cube.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/graphics/shapes/Plane.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/math/Matrix4.kt
rm -f src/main/kotlin/com/bingbaihanji/fxgl3d/scene/math/Vec3.kt
```

- [ ] **Step 2: Verify compilation after cleanup**

```bash
mvn clean compile
```

Expected: compilation succeeds with no references to deleted files.

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "chore: remove old Java code and migrated Kotlin files"
```

---

## Plan Summary

| Task | Component | Status |
|------|-----------|--------|
| 1 | Directory structure | □ |
| 2 | Disposable interface | □ |
| 3 | EventBus | □ |
| 4 | MathUtils | □ |
| 5 | Config | □ |
| 6 | Model layer (Vertex, Mesh, Material, Transform, Model) | □ |
| 7 | Model unit tests | □ |
| 8-9 | LoaderRegistry + interface | □ |
| 10 | ObjLoader + tests | □ |
| 11 | StlLoader + tests | □ |
| 12 | PlyLoader + tests | □ |
| 13 | PcdLoader | □ |
| 14 | GltfLoader (Kotlin rewrite) | □ |
| 15 | ArcballCamera + Projection | □ |
| 16 | GPUBuffer + VertexLayout | □ |
| 17 | ShaderManager | □ |
| 18 | Shader resource files | □ |
| 19 | LightManager + UniformBuffer | □ |
| 20 | Renderer + 4 RenderPasses | □ |
| 21 | GridHelper + AxisHelper | □ |
| 22 | SceneManager + SceneObject + SceneGraph | □ |
| 23 | UI layer (all panels) | □ |
| 24 | App.kt entry point | □ |
| 25 | Integration + compile fix | □ |
| 26 | Cleanup old code | □ |

The plan is extensive. Let me continue writing.
