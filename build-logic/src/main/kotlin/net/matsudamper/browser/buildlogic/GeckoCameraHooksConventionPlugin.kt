package net.matsudamper.browser.buildlogic

import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * GeckoView に含まれる libwebrtc のカメラ処理から、アプリの GeckoCameraCapture を呼び出すように書き換える。
 *
 * GeckoView はカメラのズームも、使用中のカメラの切り替えも公開していない。
 */
class GeckoCameraHooksConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants { variant ->
                variant.instrumentation.transformClassesWith(
                    GeckoCameraClassVisitorFactory::class.java,
                    InstrumentationScope.ALL,
                ) {}
                variant.instrumentation.setAsmFramesComputationMode(
                    FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS,
                )
            }
        }
    }
}

abstract class GeckoCameraClassVisitorFactory : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor {
        val apiVersion = instrumentationContext.apiVersion.get()
        return when (classContext.currentClassData.className) {
            CAPTURE_SESSION_CLASS -> CaptureSessionVisitor(apiVersion, nextClassVisitor)
            else -> CapturerVisitor(apiVersion, nextClassVisitor)
        }
    }

    override fun isInstrumentable(classData: ClassData): Boolean {
        return classData.className == CAPTURE_SESSION_CLASS || classData.className == CAPTURER_CLASS
    }

    private companion object {
        const val CAPTURE_SESSION_CLASS = "org.webrtc.Camera2Session\$CaptureSessionCallback"
        const val CAPTURER_CLASS = "org.webrtc.videoengine.VideoCaptureAndroid"
    }
}

private const val HOOKS = "net/matsudamper/browser/camera/GeckoCameraCapture"
private const val CAPTURER = "org/webrtc/videoengine/VideoCaptureAndroid"
private const val VIDEO_CAPTURER = "Lorg/webrtc/CameraVideoCapturer;"
private const val CAPTURER_OBSERVER = "Lorg/webrtc/CapturerObserver;"
private const val CAPTURE_REQUEST = "Landroid/hardware/camera2/CaptureRequest;"
private const val CAPTURE_REQUEST_BUILDER = "android/hardware/camera2/CaptureRequest\$Builder"
private const val CAPTURE_SESSION = "android/hardware/camera2/CameraCaptureSession"
private const val REPEATING_REQUEST_ARGUMENTS =
    "$CAPTURE_REQUEST" + "Landroid/hardware/camera2/CameraCaptureSession\$CaptureCallback;Landroid/os/Handler;"

/** GeckoView の更新で書き換え先が無くなったことに、ビルドの時点で気付けるようにする */
private abstract class HookVisitor(
    apiVersion: Int,
    nextClassVisitor: ClassVisitor,
    private val expectedHooks: Set<String>,
) : ClassVisitor(apiVersion, nextClassVisitor) {
    private val insertedHooks = mutableSetOf<String>()

    protected fun onHookInserted(name: String) {
        insertedHooks += name
    }

    override fun visitEnd() {
        val missingHooks = expectedHooks - insertedHooks
        check(missingHooks.isEmpty()) { "GeckoView のカメラ処理を書き換えられませんでした: $missingHooks" }
        super.visitEnd()
    }
}

private class CaptureSessionVisitor(
    private val apiVersion: Int,
    nextClassVisitor: ClassVisitor,
) : HookVisitor(apiVersion, nextClassVisitor, setOf("build", "setRepeatingRequest")) {
    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?,
    ): MethodVisitor {
        val visitor = super.visitMethod(access, name, descriptor, signature, exceptions)
        return object : MethodVisitor(apiVersion, visitor) {
            override fun visitMethodInsn(
                opcode: Int,
                owner: String,
                name: String,
                descriptor: String,
                isInterface: Boolean,
            ) {
                when {
                    owner == CAPTURE_REQUEST_BUILDER && name == "build" -> {
                        super.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            HOOKS,
                            "buildCaptureRequest",
                            "(L$CAPTURE_REQUEST_BUILDER;)$CAPTURE_REQUEST",
                            false,
                        )
                        onHookInserted(name)
                    }

                    owner == CAPTURE_SESSION && name == "setRepeatingRequest" -> {
                        super.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            HOOKS,
                            "setRepeatingRequest",
                            "(L$CAPTURE_SESSION;$REPEATING_REQUEST_ARGUMENTS)I",
                            false,
                        )
                        onHookInserted(name)
                    }

                    else -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                }
            }
        }
    }
}

private class CapturerVisitor(
    private val apiVersion: Int,
    nextClassVisitor: ClassVisitor,
) : HookVisitor(apiVersion, nextClassVisitor, setOf("onCapturerStarted", "onCapturerStopped")) {
    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?,
    ): MethodVisitor {
        val visitor = super.visitMethod(access, name, descriptor, signature, exceptions)
        return when (name) {
            "onCapturerStarted" -> object : MethodVisitor(apiVersion, visitor) {
                override fun visitCode() {
                    super.visitCode()
                    visitVarInsn(Opcodes.ALOAD, 0)
                    loadField("cameraVideoCapturer", VIDEO_CAPTURER)
                    loadField("deviceName", "Ljava/lang/String;")
                    visitVarInsn(Opcodes.ILOAD, 1)
                    visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        HOOKS,
                        name,
                        "($CAPTURER_OBSERVER${VIDEO_CAPTURER}Ljava/lang/String;Z)V",
                        false,
                    )
                    onHookInserted(name)
                }
            }

            "onCapturerStopped" -> object : MethodVisitor(apiVersion, visitor) {
                override fun visitCode() {
                    super.visitCode()
                    loadField("cameraVideoCapturer", VIDEO_CAPTURER)
                    visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, name, "($VIDEO_CAPTURER)V", false)
                    onHookInserted(name)
                }
            }

            else -> visitor
        }
    }

    private fun MethodVisitor.loadField(name: String, descriptor: String) {
        visitVarInsn(Opcodes.ALOAD, 0)
        visitFieldInsn(Opcodes.GETFIELD, CAPTURER, name, descriptor)
    }
}
