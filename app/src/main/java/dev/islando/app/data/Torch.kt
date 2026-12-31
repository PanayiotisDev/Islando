package dev.islando.app.data

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

private val TORCH_WORDS = listOf("torch", "flashlight", "φακός")

/** Whether one of [names], such as the channel or the icon of a notification, is about the light. */
internal fun isTorch(vararg names: String?): Boolean =
    names.any { name -> TORCH_WORDS.any { name.orEmpty().contains(it, ignoreCase = true) } }

/** Every app may do this, whoever turned the light on. Returns whether the cameras took it. */
internal fun turnTorchOff(context: Context): Boolean {
    val cameras = context.getSystemService(CameraManager::class.java)
    return try {
        val lights = cameras.cameraIdList.filter {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        lights.count { cameras.turnOff(it) } > 0
    } catch (_: CameraAccessException) {
        false
    }
}

private fun CameraManager.turnOff(cameraId: String): Boolean = try {
    setTorchMode(cameraId, false)
    true
} catch (_: CameraAccessException) {
    false // A camera app has it.
} catch (_: IllegalArgumentException) {
    false
}
