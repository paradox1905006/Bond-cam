package com.dparadox.bondcam.ui.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dparadox.bondcam.R

/** First-run notice (spec section 42). The app is unusable until it is accepted. */
@Composable
fun LegalNoticeScreen(onAccept: () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.legal_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .semantics { heading() },
                )
                Text(stringResource(R.string.legal_body_laws), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.legal_body_audio), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.legal_body_private), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.legal_body_covert), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.legal_body_telegram), style = MaterialTheme.typography.bodyLarge)
            }
            Button(
                onClick = onAccept,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.legal_accept))
            }
        }
    }
}
