// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop.preview

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.DefaultDesktopComposePreviewTester
import com.github.takahirom.roborazzi.DesktopComposePreviewTester
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.ThresholdValidator
import com.github.takahirom.roborazzi.advanceMainClockFor
import io.github.takahirom.roborazzi.captureRoboImage

/**
 * Custom Roborazzi desktop preview tester with slight anti-aliasing tolerance so minor
 * FreeType rasterizer differences across Linux versions (e.g. local dev machines vs GitHub Actions
 * Ubuntu runners) do not cause false failures when paired with pinned test fonts.
 */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
class ClapiDesktopPreviewTester :
    DesktopComposePreviewTester by DefaultDesktopComposePreviewTester(
        capturer = DefaultDesktopComposePreviewTester.Capturer { parameter ->
            val customOptions = parameter.roborazziOptions.copy(
                compareOptions = parameter.roborazziOptions.compareOptions.copy(
                    resultValidator = ThresholdValidator(0.005f),
                    imageComparator = SimpleImageComparator(maxDistance = 0.01f),
                ),
            )
            setContent(parameter.content)
            advanceMainClockFor(parameter)
            onRoot().captureRoboImage(
                filePath = parameter.filePath,
                roborazziOptions = customOptions,
            )
        },
    )
