package com.agmmtoo.sartenhto.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.agmmtoo.sartenhto.R

/** Who made the app and where its source is. */
@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val url = stringResource(R.string.about_url)
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.about_version, version))
                Text(stringResource(R.string.about_text))
                Text(stringResource(R.string.about_font), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({
                try {
                    links.openUri(url)
                } catch (e: IllegalArgumentException) {
                    // There is no browser.
                }
            }) { Text(stringResource(R.string.about_link)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
