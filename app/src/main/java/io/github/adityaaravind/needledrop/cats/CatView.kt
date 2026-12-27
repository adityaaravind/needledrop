package io.github.adityaaravind.needledrop.cats

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20.*
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** What to draw this frame. The view shows the part of the screen that starts at [left], [top] (design units). */
class Scene(val cats: List<Cat>, val left: Float, val top: Float, val glow: Int, val accent: Int)

/**
 * A see-through window with 3D cats, drawn on its own thread so that the turntable never waits for it.
 * [direct] gets the seconds since the last frame and returns the scene, or null when nothing has to be redrawn.
 */
@SuppressLint("ViewConstructor")
class CatView(context: Context, private val unit: Float, private val direct: (Float) -> Scene?) :
    TextureView(context), TextureView.SurfaceTextureListener, Choreographer.FrameCallback {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var stage: Studio? = null
    private var last = 0L

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        val t = HandlerThread("cats").also { it.start() }
        thread = t
        handler = Handler(t.looper).apply {
            post {
                stage = Studio(surface, width, height, unit)
                last = 0
                Choreographer.getInstance().postFrameCallback(this@CatView)
            }
        }
    }

    override fun doFrame(now: Long) {
        val stage = stage ?: return
        Choreographer.getInstance().postFrameCallback(this)
        val seconds = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(.1f)
        last = now
        direct(seconds)?.let(stage::draw)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        handler?.post {
            Choreographer.getInstance().removeFrameCallback(this)
            stage?.close()
            stage = null
            surface.release()
        }
        thread?.quitSafely()
        return false // released above, once the drawing thread is done with it
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        handler?.post { stage?.resize(width, height) }
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}

private const val VERTEX = """
uniform mat4 uClip; uniform mat4 uModel;
attribute vec3 aPos; attribute vec3 aNormal;
varying vec3 vObject; varying vec3 vNormal;
void main() {
    vObject = aPos;
    vNormal = mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * aNormal;
    gl_Position = uClip * uModel * vec4(aPos, 1.0);
}"""

// Parts: 0 plain, 1 head, 2 body, 3 limb, 4 eye, 5 tail, 6 shadow.
private const val FRAGMENT = """
precision highp float;
uniform vec3 uBase; uniform vec3 uSecond; uniform vec3 uGlow;
uniform float uPart; uniform float uPattern; uniform float uEyes; uniform float uGloss; uniform float uAlpha;
varying vec3 vObject; varying vec3 vNormal;

float line(float d, float w) { return 1.0 - smoothstep(w * .6, w, d); }
float blot(vec3 p) { return sin(p.x * 7.3 + 1.7) * sin(p.y * 6.1 + 4.0) + sin(p.z * 6.7 + p.x * 3.1) * .8; }

void main() {
    if (uPart > 5.5) {
        float d = length(vObject.xz);
        gl_FragColor = vec4(0.0, 0.0, 0.0, (1.0 - smoothstep(.15, 1.0, d)) * uAlpha);
        return;
    }
    vec3 p = vObject;
    vec3 n = normalize(vNormal);
    vec3 c = uBase;
    vec3 soft = vec3(1.0, .97, .93);

    if (uPattern > .5 && uPattern < 1.5) { // tabby
        float s = 0.0;
        if (uPart < 1.5 && uPart > .5) s = step(.12, p.y) * line(abs(sin(p.x * 13.0)), .52) * step(abs(p.x), .3) + step(.3, abs(p.x)) * line(abs(sin(p.y * 15.0 + 1.0)), .45) * step(p.y, .16) * step(-.3, p.y);
        else if (uPart < 2.5) s = line(abs(sin(p.y * 12.0 + abs(p.x) * 2.0)), .48) * smoothstep(.12, -.02, p.z - abs(p.x) * .6);
        else if (uPart < 3.5) s = line(abs(sin(p.y * 17.0)), .45) * step(-.3, p.y);
        else if (uPart > 4.5) s = line(abs(sin(p.y * 1.0)), .45);
        c = mix(c, uSecond, clamp(s, 0.0, 1.0) * .8);
        if (uPart < 2.5 && uPart > 1.5) c = mix(c, soft, smoothstep(.2, .3, p.z) * .7);
        if (uPart < 1.5 && uPart > .5) c = mix(c, soft, (1.0 - smoothstep(.17, .2, length((p.xy - vec2(0.0, -.17)) * vec2(.85, 1.2)))) * step(.2, p.z) * .85);
    } else if (uPattern > 1.5 && uPattern < 2.5) { // white shirt front
        if (uPart < 1.5) c = mix(c, uSecond, (1.0 - smoothstep(.2, .22, length((p.xy - vec2(0.0, -.2)) * vec2(.8, 1.0)))) * step(.15, p.z));
        else if (uPart < 2.5) c = mix(c, uSecond, (1.0 - smoothstep(.2, .22, length((p.xy - vec2(0.0, .02)) * vec2(1.0, .62)))) * step(0.0, p.z));
        else if (uPart < 3.5) c = mix(c, uSecond, 1.0 - smoothstep(-.32, -.3, p.y));
    } else if (uPattern > 2.5) { // patches
        float b = smoothstep(.5, .56, blot(p * 1.15));
        c = mix(c, mix(uSecond, vec3(.93, .55, .22), step(0.0, p.x)), b);
    }

    if (uPart > .5 && uPart < 1.5) {
        float m = abs(p.x);
        // Inside of the ears.
        float ear = length((p.xy - vec2(sign(p.x) * .365, .43)) * mat2(1.0, .25 * sign(p.x), 0.0, .62));
        c = mix(c, vec3(.98, .62, .62), (1.0 - smoothstep(.075, .09, ear)) * step(.02, p.z));
        if (p.z > .15) {
            vec3 dark = mix(vec3(.13, .09, .09), vec3(1.0, .95, .9), step(dot(c, vec3(.333)), .3));
            // Mouth: two small arcs under the nose.
            float arc = abs(length(vec2(m - .048, p.y + .165)) - .048);
            c = mix(c, vec3(.2, .11, .11), line(arc, .016) * step(p.y, -.165));
            // Rosy cheeks.
            c = mix(c, vec3(1.0, .5, .47), (1.0 - smoothstep(.02, .1, length(vec2(m - .34, (p.y + .1) * 1.3)))) * .55);
            // Closed eyes: raised arcs when happy, hanging arcs when asleep.
            if (uEyes > .5) {
                float up = uEyes < 1.5 ? 1.0 : -1.0;
                vec2 e = vec2(m - .205, p.y - .02 + up * .035);
                float lid = abs(length(e) - .078);
                c = mix(c, dark, line(lid, .026) * step(0.0, e.y * up));
            }
        }
    }

    float light = dot(n, normalize(vec3(.45, .72, .58))) * .5 + .5;
    vec3 col = c * mix(vec3(.5, .46, .52), vec3(1.1, 1.07, 1.02), light * light);
    col += c * uGlow * .5 * max(-n.y * .8 + .1, 0.0);
    vec3 h = normalize(vec3(.45, .72, .58) + vec3(0.0, 0.0, 1.0));
    float s = max(dot(n, h), 0.0);
    col += (pow(s, 90.0) * .75 + pow(s, 14.0) * .12) * uGloss;
    float rim = pow(1.0 - clamp(n.z, 0.0, 1.0), 3.0);
    col += mix(uGlow, vec3(1.0), .6) * rim * .3;
    if (uPart > 3.5 && uPart < 4.5) col += vec3(1.0) * (1.0 - smoothstep(.2, .28, length(p.xy - vec2(.34, .42))));
    gl_FragColor = vec4(col, 1.0) * uAlpha;
}"""

private const val DISTANCE = 9f
private const val VIEW = 12f // half the camera's opening angle, in degrees
private const val TAIL = 13
private const val SIDES = 9

private class Studio(private val texture: SurfaceTexture, private var width: Int, private var height: Int, private val unit: Float) {
    private val fine: Int // pixels drawn per screen pixel, in each direction
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val surface: EGLSurface
    private val program: Int
    private val uniforms = HashMap<String, Int>()
    private val clip = FloatArray(16)
    private val view = FloatArray(16)
    private lateinit var scene: Scene

    private class Loaded(val vertices: Int, val indices: Int, val count: Int)

    private val shapes: Map<Shape, Loaded>
    private val tailIndices: ByteBuffer
    private val tailVertices = floats(TAIL * SIDES * 6)

    init {
        EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1)
        val smooth = configure(samples = 4)
        val config = smooth ?: configure(samples = 0) ?: error("No OpenGL surface available")
        fine = if (smooth != null) 1 else 2 // no edge smoothing in this chip: draw at double size instead
        texture.setDefaultBufferSize(width * fine, height * fine)
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        surface = EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, surface, surface, context)

        program = glCreateProgram()
        for ((type, source) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            val ok = IntArray(1).also { glGetShaderiv(shader, GL_COMPILE_STATUS, it, 0) }[0]
            check(ok != 0) { glGetShaderInfoLog(shader) }
            glAttachShader(program, shader)
        }
        glBindAttribLocation(program, 0, "aPos")
        glBindAttribLocation(program, 1, "aNormal")
        glLinkProgram(program)
        glUseProgram(program)
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        glEnable(GL_DEPTH_TEST)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)

        shapes = with(Parts) { listOf(head, body, limb, bead, phones, shades, bow) }.associateWith { shape ->
            val ids = IntArray(2).also { glGenBuffers(2, it, 0) }
            glBindBuffer(GL_ARRAY_BUFFER, ids[0])
            glBufferData(GL_ARRAY_BUFFER, shape.vertices.size * 4, floats(shape.vertices.size).put(shape.vertices).position(0), GL_STATIC_DRAW)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ids[1])
            val bytes = ByteBuffer.allocateDirect(shape.indices.size * 2).order(ByteOrder.nativeOrder())
            bytes.asShortBuffer().put(shape.indices)
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, shape.indices.size * 2, bytes, GL_STATIC_DRAW)
            Loaded(ids[0], ids[1], shape.indices.size)
        }
        tailIndices = ByteBuffer.allocateDirect((TAIL - 1) * SIDES * 12).order(ByteOrder.nativeOrder())
        for (i in 0 until TAIL - 1) for (s in 0 until SIDES) {
            val a = i * SIDES + s
            val b = i * SIDES + (s + 1) % SIDES
            for (v in intArrayOf(a, b, a + SIDES, b, b + SIDES, a + SIDES)) tailIndices.putShort(v.toShort())
        }
        tailIndices.position(0)
    }

    private fun configure(samples: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SAMPLE_BUFFERS, samples.coerceAtMost(1), EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)
        return found[0].takeIf { count[0] > 0 }
    }

    private fun floats(count: Int) = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        texture.setDefaultBufferSize(width * fine, height * fine)
    }

    fun draw(scene: Scene) {
        this.scene = scene
        glViewport(0, 0, width * fine, height * fine)
        glClearColor(0f, 0f, 0f, 0f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        color("uGlow", scene.glow)
        for (cat in scene.cats) if (cat.pop > .01f) {
            glClear(GL_DEPTH_BUFFER_BIT)
            draw(cat)
        }
        EGL14.eglSwapBuffers(display, surface)
    }

    private fun draw(cat: Cat) {
        aim(cat)
        val p = cat.pose
        val coat = cat.coat
        val pattern = coat.pattern.toFloat()
        val eyes = cat.eyes.ordinal.toFloat()

        shadow(cat)
        val root = matrix {
            move(p.shift, p.hop, 0f)
            if (cat.flip != 0f) { move(0f, .85f, 0f); turn(-cat.flip, 1f, 0f, 0f); move(0f, -.85f, 0f) }
            turn(p.yaw, 0f, 1f, 0f)
            turn(-p.lean, 0f, 0f, 1f)
            val wide = 1 / sqrt(p.squash)
            size(cat.pop * wide, cat.pop * p.squash, cat.pop * wide)
        }
        val low = p.sit * .19f

        part(Parts.body, 2f, coat.base, coat.second, pattern, root) { move(0f, .66f - low, 0f) }
        for (side in intArrayOf(-1, 1)) {
            val left = side < 0
            part(Parts.limb, 3f, coat.base, coat.second, pattern, root) {
                move(side * .24f, .95f - low, .03f)
                turn(side * if (left) p.outL else p.outR, 0f, 0f, 1f)
                turn(-if (left) p.armL else p.armR, 1f, 0f, 0f)
                size(.92f, 1f, .92f)
            }
            part(Parts.limb, 3f, coat.base, coat.second, pattern, root) {
                move(side * .17f, .45f - low * 1.5f, .02f)
                turn(side * p.spread, 0f, 0f, 1f)
                turn(-if (left) p.legL else p.legR, 1f, 0f, 0f)
                size(1.12f, .93f, 1.12f)
            }
        }
        tail(cat, matrix(root) { move(0f, .12f - low * .4f, 0f) })

        val head = matrix(root) {
            move(0f, 1.0f - low, 0f)
            turn(-p.headRoll, 0f, 0f, 1f)
            turn(p.headYaw, 0f, 1f, 0f)
            turn(p.headPitch, 1f, 0f, 0f)
            move(0f, .36f, .03f)
        }
        part(Parts.head, 1f, coat.base, coat.second, pattern, head, eyes = eyes) {}
        part(Parts.bead, 0f, 0xFFE8707A.toInt(), 0, 0f, head) { move(0f, -.105f, .475f); size(.047f, .032f, .03f) }
        if (cat.eyes == Eyes.Open && coat.extra != Extra.Shades) for (side in intArrayOf(-1, 1)) {
            val blink = if (cat.time * .31f % 1f < .035f) .12f else 1f
            part(Parts.bead, 4f, 0xFF17120F.toInt(), 0, 0f, head, gloss = 1.4f) { move(side * .205f, .02f, .385f); turn(side * 16f, 0f, 1f, 0f); size(.082f, .108f * blink, .05f) }
        }
        when (coat.extra) {
            Extra.Phones -> part(Parts.phones, 0f, scene.accent, 0, 0f, head, gloss = 1.3f) {}
            Extra.Shades -> part(Parts.shades, 0f, 0xFF17141A.toInt(), 0, 0f, head, gloss = 2f) { move(0f, .035f, .43f) }
            Extra.Bow -> part(Parts.bow, 0f, scene.accent, 0, 0f, root, gloss = 1.2f) { move(0f, .93f - low, .27f) }
            Extra.None -> Unit
        }
    }

    /** Places a small camera of its own in front of (or above) each cat, so none looks stretched at the edge of the screen. */
    private fun aim(cat: Cat) {
        val unitsHigh = height / unit
        val unitsWide = width / unit
        val span = DISTANCE * tan(VIEW * PI.toFloat() / 180)
        val zoom = cat.size / unitsHigh * span
        val lens = FloatArray(16).also { Matrix.perspectiveM(it, 0, VIEW * 2, 1f, 4f, 14f) }
        val place = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        place[0] = zoom * unitsHigh / unitsWide
        place[5] = zoom
        place[12] = (cat.x - scene.left) / unitsWide * 2 - 1
        place[13] = 1 - (cat.y - scene.top) / unitsHigh * 2
        // Column 3 multiplies w here because the lens puts depth into w.
        val shifted = FloatArray(16)
        Matrix.multiplyMM(shifted, 0, place, 0, lens, 0)
        shifted.copyInto(clip)
        Matrix.setIdentityM(view, 0)
        Matrix.translateM(view, 0, 0f, 0f, -DISTANCE)
        if (cat.above == null) Matrix.rotateM(view, 0, 9f, 1f, 0f, 0f)
        else {
            Matrix.rotateM(view, 0, -cat.above, 0f, 0f, 1f)
            Matrix.rotateM(view, 0, 90f, 1f, 0f, 0f)
        }
        glUniformMatrix4fv(uniform("uClip"), 1, false, clip, 0)
    }

    private class Build(val m: FloatArray) {
        fun move(x: Float, y: Float, z: Float) = Matrix.translateM(m, 0, x, y, z)
        fun turn(degrees: Float, x: Float, y: Float, z: Float) = Matrix.rotateM(m, 0, degrees, x, y, z)
        fun size(x: Float, y: Float, z: Float) = Matrix.scaleM(m, 0, x, y, z)
    }

    private fun matrix(from: FloatArray = view, steps: Build.() -> Unit) = Build(from.copyOf()).apply(steps).m

    private fun part(shape: Shape, part: Float, base: Int, second: Int, pattern: Float, from: FloatArray, eyes: Float = 0f, gloss: Float = 1f, steps: Build.() -> Unit) {
        val loaded = shapes.getValue(shape)
        material(part, base, second, pattern, eyes, gloss, 1f)
        glUniformMatrix4fv(uniform("uModel"), 1, false, matrix(from, steps), 0)
        glBindBuffer(GL_ARRAY_BUFFER, loaded.vertices)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, loaded.indices)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 24, 0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 24, 12)
        glDrawElements(GL_TRIANGLES, loaded.count, GL_UNSIGNED_SHORT, 0)
    }

    private fun shadow(cat: Cat) {
        val near = (1 - cat.pose.hop * 2.2f).coerceIn(.3f, 1f) * cat.pop
        glDepthMask(false)
        glDisable(GL_DEPTH_TEST)
        material(6f, 0, 0, 0f, 0f, 0f, if (cat.above == null) .42f * near else .5f * near)
        val m = matrix {
            if (cat.above == null) { move(cat.pose.shift - .06f, .0f, .1f); size(.62f * near, 1f, .5f) }
            else {
                // The lamp stays up and to the right while the kitten turns, so undo the turn before offsetting.
                turn(cat.above, 0f, -1f, 0f); move(-.13f, 0f, .16f); turn(cat.above, 0f, 1f, 0f)
                size(.95f, 1f, .95f)
            }
        }
        glUniformMatrix4fv(uniform("uModel"), 1, false, m, 0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        val square = floats(24).put(floatArrayOf(-1f, 0f, -1f, 0f, 1f, 0f, 1f, 0f, -1f, 0f, 1f, 0f, -1f, 0f, 1f, 0f, 1f, 0f, 1f, 0f, 1f, 0f, 1f, 0f))
        square.position(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 24, square)
        square.position(3); glVertexAttribPointer(1, 3, GL_FLOAT, false, 24, square)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glEnable(GL_DEPTH_TEST)
        glDepthMask(true)
    }

    /** The tail bends, so its tube is rebuilt every frame. */
    private fun tail(cat: Cat, model: FloatArray) {
        val line = tail(cat, TAIL)
        tailVertices.position(0)
        for (i in 0 until TAIL) {
            val a = (i - 1).coerceAtLeast(0) * 3
            val b = (i + 1).coerceAtMost(TAIL - 1) * 3
            var dx = line[b] - line[a]; var dy = line[b + 1] - line[a + 1]; var dz = line[b + 2] - line[a + 2]
            val l = sqrt(dx * dx + dy * dy + dz * dz); dx /= l; dy /= l; dz /= l
            // Two directions across the tube.
            val ul = sqrt(dy * dy + dz * dz).coerceAtLeast(1e-4f)
            val uy = dz / ul; val uz = -dy / ul
            val vx = dy * uz - dz * uy; val vy = -dx * uz; val vz = dx * uy
            val end = i == TAIL - 1
            val r = if (end) .018f else .078f - .012f * i / TAIL
            for (s in 0 until SIDES) {
                val t = (s * 2 * PI / SIDES).toFloat()
                val nx = vx * sin(t); val ny = uy * cos(t) + vy * sin(t); val nz = uz * cos(t) + vz * sin(t)
                tailVertices.put(line[i * 3] + nx * r).put(line[i * 3 + 1] + ny * r).put(line[i * 3 + 2] + nz * r).put(nx).put(ny).put(nz)
            }
        }
        val tip = cat.coat.pattern == 2
        material(5f, cat.coat.base, cat.coat.second, 0f, 0f, 1f, 1f)
        glUniformMatrix4fv(uniform("uModel"), 1, false, model, 0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
        tailVertices.position(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 24, tailVertices)
        tailVertices.position(3); glVertexAttribPointer(1, 3, GL_FLOAT, false, 24, tailVertices)
        val all = (TAIL - 1) * SIDES * 6
        val plain = if (tip) (TAIL - 4) * SIDES * 6 else all
        tailIndices.position(0)
        glDrawElements(GL_TRIANGLES, plain, GL_UNSIGNED_SHORT, tailIndices)
        if (tip) {
            color("uBase", cat.coat.second)
            tailIndices.position(plain * 2)
            glDrawElements(GL_TRIANGLES, all - plain, GL_UNSIGNED_SHORT, tailIndices)
        }
    }

    private fun material(part: Float, base: Int, second: Int, pattern: Float, eyes: Float, gloss: Float, alpha: Float) {
        glUniform1f(uniform("uPart"), part)
        color("uBase", base)
        color("uSecond", second)
        glUniform1f(uniform("uPattern"), pattern)
        glUniform1f(uniform("uEyes"), eyes)
        glUniform1f(uniform("uGloss"), gloss)
        glUniform1f(uniform("uAlpha"), alpha)
    }

    private fun uniform(name: String) = uniforms.getOrPut(name) { glGetUniformLocation(program, name) }

    private fun color(name: String, argb: Int) =
        glUniform3f(uniform(name), (argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f)

    fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
    }
}
