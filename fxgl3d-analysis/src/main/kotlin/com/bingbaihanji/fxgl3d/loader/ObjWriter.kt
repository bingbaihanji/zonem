package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.loader.ModelWriter
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Transform
import org.joml.Matrix4f
import org.joml.Vector3f
import java.io.File

class ObjWriter : ModelWriter {
    override fun getExtension(): String = ".obj"

    override fun write(model: Model, transform: Transform, path: String) {
        val mat = transform.getMatrix()
        val normalMat = Matrix4f(mat).invert().transpose()
        val tmpPos = Vector3f()
        val tmpNrm = Vector3f()

        val sb = StringBuilder()
        sb.appendLine("# Exported by FXGL3D")
        sb.appendLine("o ${model.name}")

        var vertOffset = 0
        for (mesh in model.meshes) {
            val verts = mesh.vertices
            // Transformed positions
            for (v in verts) {
                mat.transformPosition(v.position, tmpPos)
                sb.appendLine("v ${tmpPos.x} ${tmpPos.y} ${tmpPos.z}")
            }
            // Transformed normals
            for (v in verts) {
                normalMat.transformDirection(v.normal, tmpNrm).normalize()
                sb.appendLine("vn ${tmpNrm.x} ${tmpNrm.y} ${tmpNrm.z}")
            }
            // TexCoords (unchanged)
            for (v in verts) {
                sb.appendLine("vt ${v.texCoords[0]} ${v.texCoords[1]}")
            }
            // Faces
            for (i in mesh.indices.indices step 3) {
                if (i + 2 >= mesh.indices.size) break
                val a = mesh.indices[i] + 1 + vertOffset
                val b = mesh.indices[i + 1] + 1 + vertOffset
                val c = mesh.indices[i + 2] + 1 + vertOffset
                sb.appendLine("f $a/$a/$a $b/$b/$b $c/$c/$c")
            }
            vertOffset += verts.size
        }
        File(path).writeText(sb.toString())
    }
}
