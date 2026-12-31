package com.transformer.anyformat

import com.transformer.anyformat.core.*
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class ModelsTest : EngineTest() {
    @Test fun everyFormatFromAModel() = test { everything(fixture("cube.obj"), FileKind.MODEL) }
    @Test fun everyFormatFromAFont() = test { everything(file("inter.ttf", File(System.getProperty("fixtures"), "../../../TransformerAndroid/app/src/main/res/font/inter.ttf").readBytes()), FileKind.FONT) }

    /** A ring, in several colours, with a picture on it. */
    private fun ring() = Model().apply {
        val n = 48; val m = 24
        val p = ArrayList<Float>(); val c = ArrayList<Int>(); val u = ArrayList<Float>(); val t = ArrayList<Int>()
        for (i in 0 until n) for (j in 0 until m) { val a = i * 2 * Math.PI / n; val b = j * 2 * Math.PI / m; p += ((2 + 0.8 * cos(b)) * cos(a)).toFloat(); p += (0.8 * sin(b)).toFloat(); p += ((2 + 0.8 * cos(b)) * sin(a)).toFloat() }
        for (i in 0 until n) for (j in 0 until m) for (corner in listOf(listOf(0 to 0, 1 to 1, 1 to 0), listOf(0 to 0, 0 to 1, 1 to 1))) { for ((x, y) in corner) { c += (i + x) % n * m + (j + y) % m; u += (i + x) * 4f / n; u += (j + y) * 2f / m }; t += if (i < n / 2) 0 else 1 }
        points = p.toFloatArray(); corners = c.toIntArray(); places = u.toFloatArray(); painted = t.toIntArray()
        paints += Model.Paint(0xFF3366CC.toInt()); paints += Model.Paint(-1, Images.png(drawing()))
    }

    @Test fun modelsRoundTrip() = test {
        val ring = ring()
        val kept = File(File(System.getProperty("documents")!!).parentFile, "results/ring").apply { deleteRecursively(); mkdirs() }
        for (ext in Models.targets) {
            val file = File(kept, "ring.$ext")
            Models.write(ring, file, ext)
            assertEquals(ext, FileKind.MODEL, FileKind.detect(file))
            val back = Models.read(file)
            assertEquals(ext, ring.count, back.count)
            for (t in listOf(0, 777, ring.count - 1)) for (k in 0..2) for (x in 0..2) assertEquals("$ext $t", ring.points[ring.corners[t * 3 + k] * 3 + x], back.points[back.corners[t * 3 + k] * 3 + x], 0.0001f)
            if (ext == "usdz") { assertEquals(2, back.paints.size); assertNotNull(back.paints[1].picture); assertEquals(ring.places!![5], back.places!![5], 0.0001f) }
            File(kept, "ring-$ext.png").writeBytes(Images.png(Models.draw(back, 400)))
        }
        val c = Usd.linear(ring.paints[0].color)
        assertTrue(c[0] < c[1] && c[1] < c[2])
    }

    @Test fun otherSpellings() = test {
        val ply = "ply\nformat ascii 1.0\nelement vertex 4\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nelement face 1\nproperty list uchar int vertex_indices\nend_header\n0 0 0 255 0 0\n1 0 0 0 255 0\n1 1 0 0 0 255\n0 1 0 255 255 0\n4 0 1 2 3\n"
        assertEquals(2, Models.read(file("a.ply", ply)).count)
        assertEquals(1, Models.read(file("a.stl", "solid x\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid x\n")).count)
        assertEquals(1, Models.read(file("b.obj", "v 0 0 0\nv 1 0 0\nv 0 1 0\nf -3//1 -2//1 -1//1\n")).count)
        val usda = "#usda 1.0\n(\n    upAxis = \"Z\"\n)\ndef Xform \"A\" (\n    kind = \"component\"\n)\n{\n    double3 xformOp:translate = (0, 0, 5)\n    uniform token[] xformOpOrder = [\"xformOp:translate\"]\n    def Mesh \"M\"\n    {\n        int[] faceVertexCounts = [3]\n        int[] faceVertexIndices = [0, 1, 2]\n        point3f[] points = [(0, 0, 0), (1, 0, 0), (0, 1, 0)]\n    }\n}\n"
        val m = Models.read(file("a.usda", usda))
        assertEquals(1, m.count)
        assertTrue("z is up there and y here", abs(m.points[1] - 5) < 0.001)
        for (bad in listOf("f 1 2 3\n", "", "v x y z\n")) try { Models.read(file("bad.obj", bad)); fail("read a broken model") } catch (_: AppError) {}
    }

    @Test fun fontsHaveNames() = test {
        val font = File(System.getProperty("fixtures"), "../../../TransformerAndroid/app/src/main/res/font/inter.ttf")
        assertTrue(Fonts.names(font).toString(), "Inter" in Fonts.names(font)[0]!!)
        words.clear()
        convert(file("inter.ttf", font.readBytes()), "pdf", "Sample sheet")
        assertTrue("The quick brown fox jumps over the lazy dog" in words)
        try { Fonts.read(file("broken.ttf", "nothing")); fail("read a broken font") } catch (_: AppError) {}
    }
}
