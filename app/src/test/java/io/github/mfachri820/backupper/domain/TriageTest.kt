package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TriageTest {

    @Test
    fun `default mapping matches the brief`() {
        val m = SwipeMapping.DEFAULT
        assertThat(m.decisionFor(SwipeDirection.LEFT)).isEqualTo(TriageDecision.DELETE)
        assertThat(m.decisionFor(SwipeDirection.RIGHT)).isEqualTo(TriageDecision.KEEP)
        assertThat(m.decisionFor(SwipeDirection.UP)).isEqualTo(TriageDecision.SSD)
        assertThat(m.decisionFor(SwipeDirection.DOWN)).isEqualTo(TriageDecision.LATER)
    }

    @Test
    fun `remapping swaps so every decision stays reachable`() {
        val m = SwipeMapping.DEFAULT.with(SwipeDirection.LEFT, TriageDecision.KEEP)
        assertThat(m.decisionFor(SwipeDirection.LEFT)).isEqualTo(TriageDecision.KEEP)
        assertThat(m.decisionFor(SwipeDirection.RIGHT)).isEqualTo(TriageDecision.DELETE)
        assertThat(SwipeDirection.entries.map { m.decisionFor(it) }.toSet()).hasSize(4)
    }

    @Test
    fun `mapping survives encode and decode, bad input falls back to default`() {
        val m = SwipeMapping.DEFAULT.with(SwipeDirection.UP, TriageDecision.LATER)
        assertThat(SwipeMapping.decode(m.encode())).isEqualTo(m)
        assertThat(SwipeMapping.decode("LEFT=KEEP,RIGHT=KEEP")).isEqualTo(SwipeMapping.DEFAULT)
        assertThat(SwipeMapping.decode("garbage")).isEqualTo(SwipeMapping.DEFAULT)
    }

    @Test
    fun `decisions map to tray actions`() {
        assertThat(TriageDecision.KEEP.trayAction).isNull()
        assertThat(TriageDecision.DELETE.trayAction).isEqualTo(TrayAction.DELETE)
        assertThat(TriageDecision.SSD.trayAction).isEqualTo(TrayAction.MOVE_TO_SSD)
        assertThat(TriageDecision.LATER.trayAction).isEqualTo(TrayAction.LATER)
    }

    @Test
    fun `file sources round trip`() {
        listOf(
            FileSource.Folder("DCIM/Camera"),
            FileSource.Folder(""),
            FileSource.Kind(FileKind.VIDEO),
            FileSource.Group(SmartGroup.SCREENSHOTS),
            FileSource.Search("a:b c"),
            FileSource.Inbox,
            FileSource.Explore(ExploreQuery()),
            FileSource.Explore(ExploreQuery(ExploreSort.FOLDER, folder = "DCIM/a|b", includeVideos = false)),
            FileSource.Explore(ExploreQuery(ExploreSort.NAME_ZA, folder = "")),
        ).forEach { assertThat(FileSource.decode(it.encode())).isEqualTo(it) }
    }
}
