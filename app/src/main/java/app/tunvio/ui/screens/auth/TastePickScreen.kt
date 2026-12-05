package app.tunvio.ui.screens.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunvio.R
import app.tunvio.data.local.TastePick
import app.tunvio.data.local.TastePickPreferences
import app.tunvio.data.local.TastePickState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * First-launch taste pick state. [state] stays null until DataStore
 * has answered, so the login gate never guesses: a user who already
 * picked must not be shown the pick again because of a slow read.
 */
@HiltViewModel
class TastePickViewModel @Inject constructor(
    private val tastePickPreferences: TastePickPreferences,
) : ViewModel() {
    val state: StateFlow<TastePickState?> = tastePickPreferences.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun savePicks(artists: Set<String>) {
        viewModelScope.launch { tastePickPreferences.savePicks(artists) }
    }
}

/**
 * The first-launch taste pick (v1.17.0): one grid of artists, Next
 * locked until at least [TastePick.MIN_PICKS] are picked, with a live
 * counter. Picks are stored locally and merged into the feed's local
 * affinity — a fresh install's Home leads with these artists instead
 * of anonymous regional browse. Deliberately no artwork and no
 * network: names on monochrome tiles, in the login screen's identity.
 */
@Composable
fun TastePickScreen(
    onFinished: () -> Unit,
    viewModel: TastePickViewModel,
) {
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val canContinue = TastePick.canContinue(selected.size)

    Scaffold(containerColor = Color(0xFF0A0A0A)) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(padding)
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(28.dp))
            Text(
                stringResource(R.string.taste_title),
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                color = Color.White,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.taste_subtitle, TastePick.MIN_PICKS),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFF9E9E9E),
            )
            Spacer(Modifier.height(20.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(TastePick.STARTER_ARTISTS) { artist ->
                    val isSelected = artist in selected
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) Color.White else Color(0xFF161616))
                            .border(
                                width = 1.dp,
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable {
                                selected = if (isSelected) selected - artist else selected + artist
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            artist,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Color.Black else Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 10.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.taste_counter, selected.size, TastePick.MIN_PICKS),
                style = MaterialTheme.typography.bodyMedium,
                color = if (canContinue) Color.White else Color(0xFF8A8A8A),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    viewModel.savePicks(selected)
                    onFinished()
                },
                enabled = canContinue,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                    disabledContainerColor = Color(0xFF3A3A3A),
                    disabledContentColor = Color(0xFF9E9E9E),
                ),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Text(stringResource(R.string.taste_next), fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
