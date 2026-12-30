package dev.islando.app.service

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import dev.islando.app.core.OverlayHostKind

/** Something that can carry the island window. */
interface OverlayWindowHost {
    val kind: OverlayHostKind

    /** Supplies the `WindowManager`; for accessibility this must be the service, which has the token. */
    val context: Context
    val windowType: Int
}

internal class ApplicationOverlayHost(appContext: Context) : OverlayWindowHost {
    override val kind = OverlayHostKind.APPLICATION_OVERLAY
    override val windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    override val context: Context = appContext.createWindowContext(
        appContext.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
        windowType,
        null,
    )
}
