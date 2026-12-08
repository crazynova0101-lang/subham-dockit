package com.dockit.app.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import android.widget.Toast
import com.dockit.app.R
import com.dockit.app.core.PageSize
import com.dockit.app.core.Prefs
import com.dockit.app.ui.ChoiceRow

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var key by remember { mutableStateOf(prefs.cloudConvertKey) }
    var pageSize by remember { mutableStateOf(prefs.pageSize) }
    val saved = stringResource(R.string.settings_saved)

    Column(modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        ChoiceRow(stringResource(R.string.settings_default_page), PageSize.entries, pageSize, { it.label }) {
            pageSize = it
            prefs.pageSize = it
        }
        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        Text(stringResource(R.string.settings_api_key), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_api_help), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp))
        OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            prefs.cloudConvertKey = key
            Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
        }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.save)) }
        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline)
    }
}
