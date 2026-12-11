package com.ddc.wear.translate.tile

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ProtoLayoutScope
import androidx.wear.protolayout.expression.VersionBuilders
import androidx.wear.protolayout.material3.materialScopeWithResources
import androidx.wear.tiles.renderer.TileRenderer
import com.ddc.wear.translate.ui.PIXEL_WATCH
import com.ddc.wear.translate.ui.PIXEL_WATCH_LARGE
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the real tile layout with the platform's tile renderer and saves it as an image. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PIXEL_WATCH, application = Application::class)
class TileTest {

    private fun render(name: String, content: TileContent, sizeDp: Int = 192) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val scope = ProtoLayoutScope()
        val device = DeviceParametersBuilders.DeviceParameters.Builder()
            .setScreenWidthDp(sizeDp)
            .setScreenHeightDp(sizeDp)
            .setScreenDensity(2f)
            .setFontScale(1f)
            .setDevicePlatform(DeviceParametersBuilders.DEVICE_PLATFORM_WEAR_OS)
            .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND)
            .setRendererSchemaVersion(VersionBuilders.VersionInfo.Builder().setMajor(1).setMinor(600).build())
            .build()
        val element = materialScopeWithResources(
            context = activity,
            protoLayoutScope = scope,
            deviceConfiguration = device,
            allowDynamicTheme = false,
            defaultColorScheme = TileColorScheme,
        ) { tileLayout(content) }

        val parent = FrameLayout(activity)
        parent.setBackgroundColor(android.graphics.Color.BLACK)
        val sizePx = sizeDp * 2
        activity.setContentView(parent, ViewGroup.LayoutParams(sizePx, sizePx))

        val renderer = TileRenderer(activity, { it.run() }, { })
        val future = renderer.inflateAsync(
            LayoutElementBuilders.Layout.fromLayoutElement(element),
            scope.collectResources(),
            parent,
        )
        val deadline = System.currentTimeMillis() + 10_000
        while (!future.isDone && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(10)
        }
        assertTrue("tile was not inflated in time", future.isDone)
        future.get()
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(sizePx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(sizePx, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, sizePx, sizePx)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("the tile is empty", parent.childCount > 0)
        parent.captureRoboImage(
            filePath = "build/screens/$name.png",
            roborazziOptions = RoborazziOptions(recordOptions = RoborazziOptions.RecordOptions(applyDeviceCrop = true)),
        )
    }

    @Test
    fun tile() = render("tile", TileContent("French", "English"))

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun tile_french() = render("tile_fr", TileContent("Français", "Anglais"))

    @Test
    fun tile_codes() = render("tile_codes", TileContent("ZH", "PT"))

    @Test
    fun tile_detect() = render("tile_detect", TileContent("Detect", "English"))

    @Test
    @Config(qualifiers = PIXEL_WATCH_LARGE)
    fun tile_large_screen() = render("tile_large", TileContent("French", "English"), sizeDp = 228)
}
