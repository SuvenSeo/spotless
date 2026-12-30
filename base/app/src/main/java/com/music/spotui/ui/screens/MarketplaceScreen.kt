package com.music.spotui.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.theme.LookMuted
import com.music.spotui.ui.theme.LookText

/** The curated destination does not open or refresh a legacy extension repository. */
@Composable
internal fun MarketplaceScreen(navController: NavController) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    fun clearSearch() { searching = false; query = "" }
    BackHandler(enabled = searching, onBack = ::clearSearch)
    val searchBar: (@Composable () -> Unit)? = if (searching) {
        {
            ExtensionSearchField(query, onChange = { query = it },
                placeholderRes = R.string.curated_marketplace_search, focusOnOpen = true)
        }
    } else null
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        CuratedShelf(
            query = query,
            onBack = { if (searching) clearSearch() else navController.popBackStack() },
            onSearch = { if (searching) clearSearch() else searching = true },
            search = searchBar,
            inAppShell = true,
        )
    }
}

@Composable
internal fun MarketplaceSettingsEntry(navController: NavController) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.curated_title), color = LookText, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.curated_marketplace_entry_detail), color = LookMuted)
        OutlinedButton(onClick = { navController.navigate(Routes.Marketplace.route) { launchSingleTop = true } },
            modifier = Modifier.heightIn(min = 48.dp).testTag("curated-open-marketplace")) {
            Text(stringResource(R.string.curated_marketplace_open))
        }
    }
}
