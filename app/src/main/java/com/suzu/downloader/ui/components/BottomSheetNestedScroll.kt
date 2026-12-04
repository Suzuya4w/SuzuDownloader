package com.suzu.downloader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * Mencegah sisa fling / overscroll dari daftar scrollable di dalam ModalBottomSheet
 * membocorkan kecepatan ke sheet (yang memicu glitch sheet memantul naik-turun sendiri),
 * sambil tetap membiarkan drag manual perlahan dari batas atas menutup sheet.
 */
@Composable
fun Modifier.preventSheetBounceOnScroll(
    canScrollBackward: () -> Boolean,
): Modifier {
    val latestCanScrollBackward by rememberUpdatedState(canScrollBackward)
    val connection = remember {
        object : NestedScrollConnection {
            private var sawListScrollInGesture = false

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && latestCanScrollBackward()) {
                    sawListScrollInGesture = true
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (consumed.y != 0f) {
                    sawListScrollInGesture = true
                }
                if (source == NestedScrollSource.SideEffect ||
                    (available.y > 0f && latestCanScrollBackward())
                ) {
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val shouldConsume = sawListScrollInGesture ||
                    latestCanScrollBackward() ||
                    available.y < 0f
                sawListScrollInGesture = false
                return if (shouldConsume) available else Velocity.Zero
            }
        }
    }
    return this.nestedScroll(connection)
}
