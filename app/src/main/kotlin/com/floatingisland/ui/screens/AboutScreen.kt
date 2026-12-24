package com.floatingisland.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.R
import com.floatingisland.core.Settings

/**
 * About screen: version, licence, privacy policy and feedback (requirements 23.8, 26.9).
 * Everything shown here is bundled in the app; nothing is fetched.
 */
@Composable
fun AboutScreen(
    graph: AppGraph,
    settings: Settings,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val versionText = remember(context) { versionText(context) }
    val privacyText = remember(context) { readPrivacyPolicy(context) }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.about_version_label) + ": " + versionText,
            style = MaterialTheme.typography.bodyMedium,
        )

        Section(stringResource(R.string.about_licence_title)) {
            Text(
                stringResource(R.string.about_licence_summary),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.about_dependencies_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.about_dependencies_list),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Section(stringResource(R.string.about_privacy_title)) {
            Text(privacyText, style = MaterialTheme.typography.bodyMedium)
        }

        Section(stringResource(R.string.about_feedback_title)) {
            Button(
                onClick = { sendFeedback(context, versionText) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.about_feedback_button))
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

private fun versionText(context: Context): String = try {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    context.getString(
        R.string.about_version_format,
        info.versionName ?: context.getString(R.string.about_version_unknown),
        info.longVersionCode.toInt(),
    )
} catch (e: Exception) {
    context.getString(R.string.about_version_unknown)
}

private fun readPrivacyPolicy(context: Context): String =
    context.resources.openRawResource(R.raw.privacy_policy)
        .bufferedReader(Charsets.UTF_8)
        .use { it.readText() }
        .trim()

private fun sendFeedback(context: Context, versionText: String) {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(context.getString(R.string.about_feedback_address)))
        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.about_feedback_subject))
        putExtra(
            Intent.EXTRA_TEXT,
            context.getString(R.string.about_feedback_body, versionText, Build.VERSION.RELEASE),
        )
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.about_feedback_no_app, Toast.LENGTH_LONG).show()
    }
}
