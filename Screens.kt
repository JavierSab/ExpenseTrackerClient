@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.expensesplitter

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun ExpenseApp(vm: ExpenseViewModel) {
    LaunchedEffect(Unit) { vm.start() }
    BackHandler(enabled = vm.step == Step.Split || vm.step == Step.Confirm) { vm.back() }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        when (vm.step) {
                            Step.Amount -> "New expense"
                            Step.Split -> "Split with"
                            Step.Confirm -> "Confirm"
                            Step.Done -> "Saved"
                            else -> "Expense Splitter"
                        }
                    )
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            when (vm.step) {
                Step.Loading -> Busy("Connecting to Google Sheets…")
                Step.Saving -> Busy("Saving expense…")
                Step.Amount -> AmountScreen(vm)
                Step.Split -> SplitScreen(vm)
                Step.Confirm -> ConfirmScreen(vm)
                Step.Done -> DoneScreen(vm)
                Step.Error -> ErrorScreen(vm)
            }
        }
    }
}

@Composable
private fun ScreenColumn(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun Busy(text: String) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(text)
    }
}

// ---------------------------------------------------------------- Screen 1

@Composable
private fun AmountScreen(vm: ExpenseViewModel) {
    val setup = vm.setup ?: return
    ScreenColumn {
        OutlinedTextField(
            value = vm.amountText,
            onValueChange = { v -> vm.amountText = v.filter { it.isDigit() || it == '.' || it == ',' } },
            label = { Text("Amount (${vm.currency})") },
            singleLine = true,
            isError = vm.amountError != null,
            supportingText = vm.amountError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = vm.description,
            onValueChange = { vm.description = it },
            label = { Text("What was it? (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = vm.category,
            onValueChange = { vm.category = it },
            label = { Text("Category (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (setup.knownCategories.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(setup.knownCategories) { c ->
                    FilterChip(
                        selected = vm.category == c,
                        onClick = { vm.category = if (vm.category == c) "" else c },
                        label = { Text(c) },
                    )
                }
            }
        }

        Text("Paid by", style = MaterialTheme.typography.titleMedium)
        setup.participants.forEach { person ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = vm.payer == person,
                        onClick = { vm.payer = person },
                        role = Role.RadioButton,
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = vm.payer == person, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(person)
            }
        }

        Button(
            onClick = vm::toSplit,
            enabled = vm.canGoToSplit,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Next") }
    }
}

// ---------------------------------------------------------------- Screen 2

@Composable
private fun SplitScreen(vm: ExpenseViewModel) {
    val setup = vm.setup ?: return
    val amount = vm.amount ?: return
    ScreenColumn {
        Text(vm.format(amount), style = MaterialTheme.typography.headlineMedium)
        Text(
            vm.perPerson?.let { "${vm.format(it)} per person" } ?: "Pick at least one person",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.selectAll(true) }) { Text("Everyone") }
            TextButton(onClick = { vm.selectAll(false) }) { Text("No one") }
        }
        setup.participants.forEach { person ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = person in vm.selected,
                        onValueChange = { vm.togglePerson(person) },
                        role = Role.Checkbox,
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = person in vm.selected, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Text(person)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text("Back") }
            Button(
                onClick = vm::toConfirm,
                enabled = vm.canGoToConfirm,
                modifier = Modifier.weight(1f),
            ) { Text("Next") }
        }
    }
}

// ---------------------------------------------------------------- Screen 3

@Composable
private fun ConfirmScreen(vm: ExpenseViewModel) {
    val setup = vm.setup ?: return
    val amount = vm.amount ?: return
    val sharedWith = setup.participants.filter { it in vm.selected }
    ScreenColumn {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryRow("Amount", vm.format(amount))
                SummaryRow("Paid by", vm.payer.orEmpty())
                SummaryRow("Split between", sharedWith.joinToString(", "))
                vm.perPerson?.let { SummaryRow("Per person", vm.format(it)) }
                if (vm.description.isNotBlank()) SummaryRow("Description", vm.description.trim())
                if (vm.category.isNotBlank()) SummaryRow("Category", vm.category.trim())
                SummaryRow("Date", LocalDate.now().toString())
                HorizontalDivider()
                Text(
                    "Will be added to “${setup.layout.tab}”.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text("Back") }
            Button(onClick = vm::confirm, modifier = Modifier.weight(1f)) { Text("Confirm") }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, modifier = Modifier.weight(0.6f), fontWeight = FontWeight.Medium)
    }
}

// ---------------------------------------------------------------- Result screens

@Composable
private fun DoneScreen(vm: ExpenseViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("✓", fontSize = 72.sp, color = MaterialTheme.colorScheme.primary)
        Text("Expense saved", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Written to row ${vm.savedRow} of “${vm.setup?.layout?.tab.orEmpty()}”.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = vm::newExpense) { Text("Add another expense") }
    }
}

@Composable
private fun ErrorScreen(vm: ExpenseViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Something went wrong", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(vm.errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(24.dp))
        Button(onClick = vm::retry) { Text("Retry") }
    }
}
