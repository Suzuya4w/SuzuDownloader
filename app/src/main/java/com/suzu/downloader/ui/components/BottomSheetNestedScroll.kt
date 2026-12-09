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

internal fun createPreventSheetBounceNestedScrollConnection(
    canScrollBackward: () -> Boolean,
): NestedScrollConnection = object : NestedScrollConnection {
    private var sawListScrollInGesture = false
    private var sheetDraggedDownInGesture = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && canScrollBackward()) {
            sawListScrollInGesture = true
        }
        return Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source == NestedScrollSource.UserInput) {
            if (consumed.y != 0f) {
                sawListScrollInGesture = true
                if (canScrollBackward()) {
                    sheetDraggedDownInGesture = false
                }
            }
            if (available.y > 0f) {
                if (canScrollBackward()) {
                    return available
                }
                // Daftar sudah mentok di atas & user menarik sheet ke bawah secara manual
                sheetDraggedDownInGesture = true
                return Offset.Zero
            }
        }
        // Jangan konsumsi NestedScrollSource.SideEffect di onPostScroll:
        // Jika SideEffect dikonsumsi, DefaultFlingBehavior mengira daftar masih bergerak
        // dan memutar animasi decay kosong ~300-800ms sehingga sheet stuck/membeku di tengah
        // sebelum onPostFling dipanggil. Material3 ModalBottomSheet hanya memproses UserInput
        // pada onPostScroll sehingga SideEffect aman dilewatkan (Offset.Zero).
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        val wasSheetDraggedDown = sheetDraggedDownInGesture
        val wasListScrolled = sawListScrollInGesture
        sheetDraggedDownInGesture = false
        sawListScrollInGesture = false

        // Jika pengguna menarik sheet ke bawah secara manual, teruskan velocity penuh ke
        // ModalBottomSheet agar langsung menutup/settle mulus tanpa jeda.
        if (wasSheetDraggedDown) {
            return Velocity.Zero
        }

        // Jika gestur murni scroll daftar (mis. fling cepat mentok atas/bawah),
        // tahan sisa velocity agar sheet tidak ikut memantul atau menutup tak sengaja.
        val shouldConsume = wasListScrolled ||
            canScrollBackward() ||
            available.y < 0f
        return if (shouldConsume) available else Velocity.Zero
    }
}

/**
 * Mencegah sisa fling / overscroll dari daftar scrollable di dalam ModalBottomSheet
 * membocorkan kecepatan ke sheet (yang memicu glitch sheet memantul naik-turun sendiri),
 * sambil tetap membiarkan tarik-tutup manual dari area konten menutup sheet secara instan.
 */
@Composable
fun Modifier.preventSheetBounceOnScroll(
    canScrollBackward: () -> Boolean,
): Modifier {
    val latestCanScrollBackward by rememberUpdatedState(canScrollBackward)
    val connection = remember {
        createPreventSheetBounceNestedScrollConnection { latestCanScrollBackward() }
    }
    return this.nestedScroll(connection)
}
