package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.loader.ModelWriter
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Transform
import org.joml.Matrix4f
import org.joml.Vector3f
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class StlWriter(private val binary: Boolean = true) : ModelWriter {
    override fun getExtension(): String = ".stl"

    override fun write(model: Model, transform: Transform, path: String) {
        val mat = transform.getMatrix()
        val normalMat = Matrix4f(mat).invert().transpose()
        val tmpPos = Vector3f()
        val tmpNrm = Vector3f()

        // Transform all vertices
        val transformed = model.meshes.map { mesh ->
            com.bingbaihanji.fxgl3d.model.Mesh(
                vertices = mesh.vertices.map { v ->
                    com.bingbaihanji.fxgl3d.model.Vertex(
                        position = mat.transformPosition(Vector3f(v.position), Vector3f()),
                        normal = normalMat.transformDirection(Vector3f(v.normal), Vector3f()).normalize(),
                        texCoords = v.texCoords.clone(),
                        color = v.color?.clone(),
                    )
                },
                indices = mesh.indices,
                renderMode = mesh.renderMode,
                materialIndex = mesh.materialIndex,
            )
        }
        val xfModel = Model(name = model.name, meshes = transformed, materials = model.materials)
        if (binary) writeBinary(xfModel, path) else writeAscii(xfModel, path)
    }

    private fun writeBinary(model: Model, path: String) {
        val allVerts = model.meshes.flatMap { mesh ->
            mesh.indices.toList().chunked(3).mapNotNull { tri ->
                if (tri.size < 3) null
                else Triple(
                    mesh.vertices[tri[0]],
                    mesh.vertices[tri[1]],
                    mesh.vertices[tri[2]]
                )
            }
        }

        val header = ByteArray(80) { 0 }
        val nameBytes = model.name.toByteArray()
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 80))

        val buf = ByteBuffer.allocate(allVerts.size * 50).order(ByteOrder.LITTLE_ENDIAN)
        for ((v0, v1, v2) in allVerts) {
            val edge1 = Vector3f(v1.position).sub(v0.position)
            val edge2 = Vector3f(v2.position).sub(v0.position)
            val normal = Vector3f(edge1).cross(edge2).normalize()
            buf.putFloat(normal.x).putFloat(normal.y).putFloat(normal.z)
            buf.putFloat(v0.position.x).putFloat(v0.position.y).putFloat(v0.position.z)
            buf.putFloat(v1.position.x).putFloat(v1.position.y).putFloat(v1.position.z)
            buf.putFloat(v2.position.x).putFloat(v2.position.y).putFloat(v2.position.z)
            buf.putShort(0)
        }

        DataOutputStream(FileOutputStream(path)).use { out ->
            out.write(header)
            out.writeInt(allVerts.size)
            out.write(buf.array(), 0, buf.position())
        }
    }

    private fun writeAscii(model: Model, path: String) {
        val sb = StringBuilder()
        sb.appendLine("solid ${model.name}")
        for (mesh in model.meshes) {
            val verts = mesh.vertices
            for (i in mesh.indices.indices step 3) {
                if (i + 2 >= mesh.indices.size) break
                val v0 = verts[mesh.indices[i]]
                val v1 = verts[mesh.indices[i + 1]]
                val v2 = verts[mesh.indices[i + 2]]
                val edge1 = Vector3f(v1.position).sub(v0.position)
                val edge2 = Vector3f(v2.position).sub(v0.position)
                val n = Vector3f(edge1).cross(edge2).normalize()
                sb.appendLine("  facet normal ${n.x} ${n.y} ${n.z}")
                sb.appendLine("    outer loop")
                sb.appendLine("      vertex ${v0.position.x} ${v0.position.y} ${v0.position.z}")
                sb.appendLine("      vertex ${v1.position.x} ${v1.position.y} ${v1.position.z}")
                sb.appendLine("      vertex ${v2.position.x} ${v2.position.y} ${v2.position.z}")
                sb.appendLine("    endloop")
                sb.appendLine("  endfacet")
            }
        }
        sb.appendLine("endsolid ${model.name}")
        File(path).writeText(sb.toString())
    }
}
