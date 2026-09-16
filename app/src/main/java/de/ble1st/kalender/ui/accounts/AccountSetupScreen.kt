package de.ble1st.kalender.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.kalender.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSetupScreen(
    onBack: () -> Unit,
    viewModel: AccountSetupViewModel = viewModel(),
) {
    val existingAccount by viewModel.existingAccount.collectAsState()

    LaunchedEffect(existingAccount) {
        if (viewModel.serverUrl.isEmpty() && existingAccount != null) {
            viewModel.serverUrl = existingAccount!!.serverUrl
            viewModel.username = existingAccount!!.username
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
                is AccountSetupViewModel.TestState.CleartextBlocked -> CleartextWarning(
                    onConfirm = {
                        viewModel.cleartextConfirmed = true
                        viewModel.testAndDiscover()
                    },
                    onCancel = { viewModel.testState = AccountSetupViewModel.TestState.Idle },
                )
                AccountSetupViewModel.TestState.Idle -> Unit
            }

            if (viewModel.discoveredCalendars.isNotEmpty()) {
                Text(stringResource(R.string.account_calendars_label), style = MaterialTheme.typography.titleMedium)
                viewModel.discoveredCalendars.forEach { calendar ->
                    ListItem(
                        headlineContent = { Text(calendar.displayName) },
                        leadingContent = {
                            Checkbox(
                                checked = calendar.url in viewModel.selectedCalendarUrls,
                                onCheckedChange = { viewModel.toggleCalendar(calendar.url) },
                            )
                        },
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

@Composable
private fun CleartextWarning(onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.cleartext_warning_title)) },
        text = { Text(stringResource(R.string.cleartext_warning_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.cleartext_warning_confirm)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cleartext_warning_cancel)) } },
    )
}
