package com.suzu.downloader.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class BottomSheetNestedScrollTest {

    @Test
    fun `manual downward dismiss from top does not swallow SideEffect or postFling velocity`() = runBlocking {
        val conn = createPreventSheetBounceNestedScrollConnection { false }

        // User menarik sheet ke bawah dari batas atas daftar
        val postDrag = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 120f),
            source = NestedScrollSource.UserInput,
        )
        assertEquals(Offset.Zero, postDrag)

        // DefaultFlingBehavior mengirim SideEffect setelah jari dilepas — TIDAK boleh dikonsumsi
        // agar decay langsung batal di frame 1 (tidak stuck di udara)
        val sideEffect = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 45f),
            source = NestedScrollSource.SideEffect,
        )
        assertEquals(Offset.Zero, sideEffect)

        // Kecepatan lepas jari harus diteruskan ke ModalBottomSheet (return Velocity.Zero)
        val flingConsumed = conn.onPostFling(
            consumed = Velocity.Zero,
            available = Velocity(0f, 2200f),
        )
        assertEquals(Velocity.Zero, flingConsumed)
    }

    @Test
    fun `fast list fling hitting top boundary still blocks leftover velocity from bouncing sheet`() = runBlocking {
        var canScrollBack = true
        val conn = createPreventSheetBounceNestedScrollConnection { canScrollBack }

        // User menggulir daftar ke atas (jari menggeser ke bawah saat daftar masih bisa scroll balik)
        conn.onPreScroll(Offset(0f, 80f), NestedScrollSource.UserInput)
        conn.onPostScroll(
            consumed = Offset(0f, 80f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )

        // Daftar mencapai batas atas di tengah fling (SideEffect), tanpa user menarik sheet manual
        canScrollBack = false
        val sideEffect = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 30f),
            source = NestedScrollSource.SideEffect,
        )
        assertEquals(Offset.Zero, sideEffect)

        // Sisa velocity fling dari daftar wajib ditahan agar sheet tidak memantul/menutup sendiri
        val leftover = Velocity(0f, 1800f)
        val flingConsumed = conn.onPostFling(
            consumed = Velocity(0f, 900f),
            available = leftover,
        )
        assertEquals(leftover, flingConsumed)
    }

    @Test
    fun `slight list scroll followed by intentional downward sheet drag still settles smoothly`() = runBlocking {
        var canScrollBack = false
        val conn = createPreventSheetBounceNestedScrollConnection { canScrollBack }

        // Jari sempat bergerak naik sedikit lalu kembali ke puncak
        canScrollBack = true
        conn.onPostScroll(
            consumed = Offset(0f, -10f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        // Kembali ke puncak dan lanjut menarik sheet ke bawah
        canScrollBack = false
        val postDrag = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 160f),
            source = NestedScrollSource.UserInput,
        )
        assertEquals(Offset.Zero, postDrag)

        val flingConsumed = conn.onPostFling(
            consumed = Velocity.Zero,
            available = Velocity(0f, 1500f),
        )
        assertEquals(Velocity.Zero, flingConsumed)
    }
}
