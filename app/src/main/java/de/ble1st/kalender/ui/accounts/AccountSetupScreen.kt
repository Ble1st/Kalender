package de.ble1st.kalender.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.kalender.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSetupScreen(
    onBack: () -> Unit,
    viewModel: AccountSetupViewModel = viewModel(),
) {
    val existingAccount by viewModel.existingAccount.collectAsStateWithLifecycle()

    LaunchedEffect(existingAccount) {
        val account = existingAccount
        if (viewModel.serverUrl.isEmpty() && account != null) {
            viewModel.serverUrl = account.serverUrl
            viewModel.username = account.username
        }
    }

    if (viewModel.saved) {
        onBack()
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.account_setup_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = viewModel.serverUrl,
                onValueChange = { viewModel.serverUrl = it },
                label = { Text(stringResource(R.string.account_server_url_label)) },
                placeholder = { Text("https://") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = viewModel.username,
                onValueChange = { viewModel.username = it },
                label = { Text(stringResource(R.string.account_username_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = viewModel.password,
                onValueChange = { viewModel.password = it },
                label = { Text(stringResource(R.string.account_password_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(onClick = viewModel::testAndDiscover, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.account_test_connection))
            }

            when (val state = viewModel.testState) {
                AccountSetupViewModel.TestState.Testing -> CircularProgressIndicator()
                AccountSetupViewModel.TestState.Success -> Text(
                    stringResource(R.string.account_test_success),
                    color = MaterialTheme.colorScheme.primary,
                )
                is AccountSetupViewModel.TestState.Error -> Text(
                    stringResource(R.string.account_test_failed) + ": " + state.message,
                    color = MaterialTheme.colorScheme.error,
                )
                AccountSetupViewModel.TestState.HttpsRequired -> Text(
                    stringResource(R.string.account_https_required),
                    color = MaterialTheme.colorScheme.error,
                )
                AccountSetupViewModel.TestState.Idle -> Unit
            }

            if (viewModel.discoveredCalendars.isNotEmpty()) {
                Text(stringResource(R.string.account_calendars_label), style = MaterialTheme.typography.titleMedium)
                viewModel.discoveredCalendars.forEach { calendar ->
                    val checked = calendar.url in viewModel.selectedCalendarUrls
                    // Ganze Zeile als ein Umschalter (Role.Checkbox) statt nur des kleinen Kästchens –
                    // größere Tippfläche und TalkBack liest Name + Zustand als eine Einheit vor.
                    ListItem(
                        headlineContent = { Text(calendar.displayName) },
                        leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                        modifier = Modifier.toggleable(
                            value = checked,
                            role = Role.Checkbox,
                            onValueChange = { viewModel.toggleCalendar(calendar.url) },
                        ),
                    )
                }
                Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.account_save))
                }
            }

            if (existingAccount != null) {
                TextButton(onClick = viewModel::removeAccount, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.account_remove), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
