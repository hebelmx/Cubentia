package dev.cubentia.app.ui.shell

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.cubentia.app.ui.library.LibraryFilterSaver
import dev.cubentia.domain.content.CaseSet
import dev.cubentia.domain.content.LibraryFilter

/**
 * Where the shell is: the tab and what is open over it. All of it survives recreation but [scrollToTwoLook]. The scroll
 * states are held above the Lesson and Settings task flows so closing either returns to the same place in the list.
 */
@Stable
internal class ShellNavState(
    tab: MutableState<Tab>,
    settings: MutableState<Boolean>,
    welcome: MutableState<Boolean?>,
    welcomeAbandoned: MutableState<Boolean>,
    stageAbandoned: MutableState<String?>,
    selectedStage: MutableState<String?>,
    openAlgorithm: MutableState<String?>,
    autoPlayAlgorithm: MutableState<Boolean>,
    openLesson: MutableState<String?>,
    libraryFilter: MutableState<LibraryFilter>,
    twoLookLocked: MutableState<Boolean>,
    scrollToTwoLook: MutableState<Boolean>,
    val learnScroll: ScrollState,
    val libraryGrid: LazyGridState,
    val libraryFamilyChips: ScrollState,
) {
    var tab by tab
    var settings by settings

    /** Whether Welcome shows; null until the cold-start decision is made. */
    var welcome by welcome
    var welcomeAbandoned by welcomeAbandoned
    var stageAbandoned by stageAbandoned
    var selectedStage by selectedStage
    var openAlgorithm by openAlgorithm
    var autoPlayAlgorithm by autoPlayAlgorithm
    var openLesson by openLesson
    var libraryFilter by libraryFilter
    var twoLookLocked by twoLookLocked
    var scrollToTwoLook by scrollToTwoLook

    /** Opens the Library tab on its OLL Cases, from the top: where the *I know 2-look* entry level lands. */
    fun openTwoLookLibrary() {
        tab = Tab.LIBRARY
        openAlgorithm = null
        libraryFilter = LibraryFilter(set = CaseSet.OLL)
        libraryGrid.requestScrollToItem(0)
    }
}

@Composable
internal fun rememberShellNavState(showWelcome: Boolean): ShellNavState {
    val tab = rememberSaveable { mutableStateOf(Tab.LEARN) }
    val settings = rememberSaveable { mutableStateOf(false) }
    val welcome = rememberSaveable { mutableStateOf<Boolean?>(if (showWelcome) null else false) }
    val welcomeAbandoned = rememberSaveable { mutableStateOf(false) }
    val stageAbandoned = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedStage = rememberSaveable { mutableStateOf<String?>(null) }
    val openAlgorithm = rememberSaveable { mutableStateOf<String?>(null) }
    val autoPlayAlgorithm = rememberSaveable { mutableStateOf(false) }
    val openLesson = rememberSaveable { mutableStateOf<String?>(null) }
    val learnScroll = rememberScrollState()
    val libraryFilter = rememberSaveable(stateSaver = LibraryFilterSaver) { mutableStateOf(LibraryFilter()) }
    val libraryGrid = rememberLazyGridState()
    val libraryFamilyChips = rememberScrollState()
    val scrollToTwoLook = remember { mutableStateOf(false) }
    val twoLookLocked = rememberSaveable { mutableStateOf(false) }
    return remember(
        tab,
        settings,
        welcome,
        welcomeAbandoned,
        stageAbandoned,
        selectedStage,
        openAlgorithm,
        autoPlayAlgorithm,
        openLesson,
        libraryFilter,
        twoLookLocked,
        scrollToTwoLook,
        learnScroll,
        libraryGrid,
        libraryFamilyChips,
    ) {
        ShellNavState(
            tab,
            settings,
            welcome,
            welcomeAbandoned,
            stageAbandoned,
            selectedStage,
            openAlgorithm,
            autoPlayAlgorithm,
            openLesson,
            libraryFilter,
            twoLookLocked,
            scrollToTwoLook,
            learnScroll,
            libraryGrid,
            libraryFamilyChips,
        )
    }
}
