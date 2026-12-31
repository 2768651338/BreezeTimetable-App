package com.haooz.softglass.platform

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import com.haooz.softglass.glass.MeltUniformHost
import com.haooz.softglass.glass.MeltUniformState

/** 平台运行时 shader 的统一 uniform 接口（SoftGlass commonMain 原声明，单平台整合时并入）。 */
interface GlassRuntimeShader {
    fun setFloatUniform(name: String, value: Float)
    fun setFloatUniform(name: String, value1: Float, value2: Float)
    fun setFloatUniform(name: String, value1: Float, value2: Float, value3: Float)
    fun setFloatUniform(name: String, value1: Float, value2: Float, value3: Float, value4: Float)
    fun setFloatUniform(name: String, values: FloatArray)
    fun setIntUniform(name: String, value: Int)
    fun setIntUniform(name: String, value1: Int, value2: Int)
    fun setIntUniform(name: String, value1: Int, value2: Int, value3: Int)
    fun setIntUniform(name: String, value1: Int, value2: Int, value3: Int, value4: Int)
    fun setIntUniform(name: String, values: IntArray)
    fun setColorUniform(name: String, color: Color)
}

/** 进程级共享编译程序池。 */
object GlassShaderRegistry {
    private val keyed = mutableMapOf<String, GlassRuntimeShader>()
    private val bySource = mutableMapOf<String, GlassRuntimeShader>()

    fun obtain(key: String, source: String): GlassRuntimeShader =
        keyed.getOrPut(key) { createGlassRuntimeShader(source) }

    fun obtainShared(source: String): GlassRuntimeShader =
        bySource.getOrPut(source) { createGlassRuntimeShader(source) }
}
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
fun createGlassRuntimeShader(source: String): GlassRuntimeShader =
    AndroidGlassRuntimeShader(android.graphics.RuntimeShader(source))

fun GlassRuntimeShader.asComposeShader(): Shader = asAndroidRuntimeShader()

fun GlassRuntimeShader.asAndroidRuntimeShader(): android.graphics.RuntimeShader =
    (this as AndroidGlassRuntimeShader).shader

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class AndroidGlassRuntimeShader(val shader: android.graphics.RuntimeShader) : GlassRuntimeShader, MeltUniformHost {

    private val uniforms = UniformCache()
    override val meltUniformState = MeltUniformState()
    override fun setFloatUniform(name: String, value: Float) {
        if (uniforms.setFloat1(name, value)) shader.setFloatUniform(name, value)
    }
    override fun setFloatUniform(name: String, value1: Float, value2: Float) {
        if (uniforms.setFloat2(name, value1, value2)) shader.setFloatUniform(name, value1, value2)
    }
    override fun setFloatUniform(name: String, value1: Float, value2: Float, value3: Float) {
        if (uniforms.setFloat3(name, value1, value2, value3)) {
            shader.setFloatUniform(name, value1, value2, value3)
        }
    }
    override fun setFloatUniform(name: String, value1: Float, value2: Float, value3: Float, value4: Float) {
        if (uniforms.setFloat4(name, value1, value2, value3, value4)) {
            shader.setFloatUniform(name, value1, value2, value3, value4)
        }
    }
    override fun setFloatUniform(name: String, values: FloatArray) {
        if (uniforms.setFloatArray(name, values)) shader.setFloatUniform(name, values)
    }
    override fun setIntUniform(name: String, value: Int) {
        if (uniforms.setInt1(name, value)) shader.setIntUniform(name, value)
    }
    override fun setIntUniform(name: String, value1: Int, value2: Int) {
        if (uniforms.setInt2(name, value1, value2)) shader.setIntUniform(name, value1, value2)
    }
    override fun setIntUniform(name: String, value1: Int, value2: Int, value3: Int) {
        if (uniforms.setInt3(name, value1, value2, value3)) {
            shader.setIntUniform(name, value1, value2, value3)
        }
    }
    override fun setIntUniform(name: String, value1: Int, value2: Int, value3: Int, value4: Int) {
        if (uniforms.setInt4(name, value1, value2, value3, value4)) {
            shader.setIntUniform(name, value1, value2, value3, value4)
        }
    }
    override fun setIntUniform(name: String, values: IntArray) {
        if (uniforms.setIntArray(name, values)) shader.setIntUniform(name, values)
    }
    override fun setColorUniform(name: String, color: Color) {
        val argb = color.toArgb()
        if (uniforms.setColor(name, argb)) shader.setColorUniform(name, argb)
    }
}
