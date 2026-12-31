package cc.vmukha.pfsense

import cc.vmukha.pfsense.ui.Section
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SectionTest {
    @Test fun forcedRefreshReplacesRunningLoad() {
        val scope = TestScope()
        val old = CompletableDeferred<String>()
        var calls = 0
        val section = Section(scope) { if (++calls == 1) old.await() else "после действия" }
        section.refresh()
        scope.runCurrent()
        section.refresh() // Без force второй запрос не начинается.
        assertEquals(1, calls)
        section.refresh(force = true)
        scope.runCurrent()
        old.complete("до действия")
        scope.runCurrent()
        assertEquals("после действия", section.state.value.data)
        assertEquals(2, calls)
    }

    @Test fun staleSectionsRefreshOnlyIfLoadedBefore() {
        val scope = TestScope()
        var calls = 0
        val section = Section(scope) { ++calls }
        section.refreshIfOlder(1000, now = Long.MAX_VALUE)
        scope.runCurrent()
        assertNull(section.state.value.data) // Не открывали — не грузим.
        section.refresh(); scope.runCurrent()
        val loadedAt = section.state.value.updatedAt!!
        section.refreshIfOlder(1000, now = loadedAt + 500); scope.runCurrent()
        assertEquals(1, calls)
        section.refreshIfOlder(1000, now = loadedAt + 1500); scope.runCurrent()
        assertEquals(2, calls)
    }
}
