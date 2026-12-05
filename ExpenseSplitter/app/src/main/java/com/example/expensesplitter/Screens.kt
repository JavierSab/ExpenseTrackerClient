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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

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

/**
 * Top-level router: shows the sheet picker until a sheet with confirmed edit access
 * is selected, then hands off to the expense-entry flow for that sheet. Switching
 * sheets (or losing access to the selected one) drops back to the picker.
 */
@Composable
fun AppRoot(sheetsVm: SheetsViewModel, expenseVm: ExpenseViewModel) {
    val selected = sheetsVm.selectedId?.let { id -> sheetsVm.entries.find { it.id == id } }
    if (selected != null && selected.status == AccessStatus.GRANTED) {
        LaunchedEffect(selected.id) { expenseVm.configure(selected.id) }
        ExpenseApp(expenseVm, sheetTitle = selected.title, onChangeSheet = sheetsVm::changeSheet)
    } else {
        SheetPickerScreen(sheetsVm)
    }
}

@Composable
fun ExpenseApp(vm: ExpenseViewModel, sheetTitle: String = "", onChangeSheet: (() -> Unit)? = null) {
    BackHandler(
        enabled = vm.step == Step.Split || vm.step == Step.Confirm ||
            vm.step == Step.SettleInput || vm.step == Step.SettleConfirm || vm.step == Step.Recent
    ) { vm.back() }

    Scaffold(
        topBar = { Column {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        when (vm.step) {
                            Step.Amount -> stringResource(R.string.title_new_expense)
                            Step.Split -> stringResource(R.string.title_split)
                            Step.Confirm -> stringResource(R.string.title_confirm)
                            Step.Done, Step.SettleDone -> stringResource(R.string.title_saved)
                            Step.SettleInput -> stringResource(R.string.title_settlement)
                            Step.SettleConfirm -> stringResource(R.string.title_confirm)
                            Step.Recent -> stringResource(R.string.title_recent)
                            else -> sheetTitle.ifBlank { stringResource(R.string.app_name) }
                        }
                    )
                },
                actions = {
                    if (onChangeSheet != null) {
                        TextButton(onClick = onChangeSheet) { Text(stringResource(R.string.action_switch_sheet)) }
                    }
                }
            )
            // Tabs for the three flows; the expense flow is the default one.
            val current = vm.flow
            if (vm.canSwitchFlow && current != null) {
                PrimaryTabRow(selectedTabIndex = current.ordinal) {
                    Flow.entries.forEach { f ->
                        Tab(
                            selected = f == current,
                            onClick = { vm.open(f) },
                            text = {
                                Text(
                                    stringResource(
                                        when (f) {
                                            Flow.Expense -> R.string.tab_expense
                                            Flow.Settlement -> R.string.tab_settlement
                                            Flow.Recent -> R.string.tab_recent
                                        }
                                    )
                                )
                            },
                        )
                    }
                }
            }
        } }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            when (vm.step) {
                Step.Loading -> Busy(stringResource(R.string.busy_connecting))
                Step.Saving -> Busy(
                    stringResource(if (vm.savingFrom.isSettlement) R.string.busy_saving_settlement else R.string.busy_saving)
                )
                Step.Amount -> AmountScreen(vm)
                Step.Split -> SplitScreen(vm)
                Step.Confirm -> ConfirmScreen(vm)
                Step.Done -> DoneScreen(vm)
                Step.SettleInput -> SettlementScreen(vm)
                Step.SettleConfirm -> SettlementConfirmScreen(vm)
                Step.SettleDone -> SettlementDoneScreen(vm)
                Step.Recent -> RecentScreen(vm)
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
            label = { Text(stringResource(R.string.label_amount, vm.currency)) },
            singleLine = true,
            isError = vm.amountError != null,
            supportingText = vm.amountError?.let { { Text(it.asString()) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = vm.description,
            onValueChange = { vm.description = it },
            label = { Text(stringResource(R.string.label_description)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = vm.category,
            onValueChange = { vm.category = it },
            label = { Text(stringResource(R.string.label_category)) },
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

        Text(stringResource(R.string.paid_by), style = MaterialTheme.typography.titleMedium)
        setup.participants.forEach { person ->
            PersonRadio(person, selected = vm.payer == person, onClick = { vm.payer = person })
        }

        Button(
            onClick = vm::toSplit,
            enabled = vm.canGoToSplit,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.action_next)) }
    }
}

@Composable
private fun PersonRadio(person: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(person)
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
            vm.perPerson?.let { stringResource(R.string.per_person_value, vm.format(it)) } ?: stringResource(R.string.pick_at_least_one),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.selectAll(true) }) { Text(stringResource(R.string.everyone)) }
            TextButton(onClick = { vm.selectAll(false) }) { Text(stringResource(R.string.no_one)) }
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
            OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_back)) }
            Button(
                onClick = vm::toConfirm,
                enabled = vm.canGoToConfirm,
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.action_next)) }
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
                SummaryRow(stringResource(R.string.summary_amount), vm.format(amount))
                SummaryRow(stringResource(R.string.paid_by), vm.payer.orEmpty())
                SummaryRow(stringResource(R.string.summary_split_between), sharedWith.joinToString(", "))
                vm.perPerson?.let { SummaryRow(stringResource(R.string.summary_per_person), vm.format(it)) }
                if (vm.description.isNotBlank()) SummaryRow(stringResource(R.string.summary_description), vm.description.trim())
                if (vm.category.isNotBlank()) SummaryRow(stringResource(R.string.summary_category), vm.category.trim())
                SummaryRow(stringResource(R.string.summary_date), LocalDate.now().toString())
                HorizontalDivider()
                Text(
                    stringResource(R.string.will_be_added_to, setup.layout.tab),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_back)) }
            Button(onClick = vm::confirm, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.title_confirm)) }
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

// ---------------------------------------------------------------- Settlement flow

@Composable
private fun SettlementScreen(vm: ExpenseViewModel) {
    val setup = vm.setup ?: return
    ScreenColumn {
        OutlinedTextField(
            value = vm.settleAmountText,
            onValueChange = { v -> vm.settleAmountText = v.filter { it.isDigit() || it == '.' || it == ',' } },
            label = { Text(stringResource(R.string.label_amount, vm.currency)) },
            singleLine = true,
            isError = vm.settleAmountError != null,
            supportingText = vm.settleAmountError?.let { { Text(it.asString()) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.label_payor), style = MaterialTheme.typography.titleMedium)
        setup.participants.forEach { person ->
            PersonRadio(person, selected = vm.settlePayor == person, onClick = { vm.pickPayor(person) })
        }

        Text(stringResource(R.string.label_payee), style = MaterialTheme.typography.titleMedium)
        setup.participants.forEach { person ->
            PersonRadio(person, selected = vm.settlePayee == person, onClick = { vm.pickPayee(person) })
        }

        Button(
            onClick = vm::toSettleConfirm,
            enabled = vm.canGoToSettleConfirm,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.action_next)) }
    }
}

@Composable
private fun SettlementConfirmScreen(vm: ExpenseViewModel) {
    val setup = vm.setup ?: return
    val amount = vm.settleAmount ?: return
    ScreenColumn {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryRow(stringResource(R.string.summary_amount), vm.format(amount))
                SummaryRow(stringResource(R.string.summary_payor), vm.settlePayor.orEmpty())
                SummaryRow(stringResource(R.string.summary_payee), vm.settlePayee.orEmpty())
                SummaryRow(stringResource(R.string.summary_date), LocalDate.now().toString())
                HorizontalDivider()
                Text(
                    stringResource(R.string.will_be_added_to_settlement, setup.layout.tab),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_back)) }
            Button(onClick = vm::confirmSettlement, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.title_confirm)) }
        }
    }
}

@Composable
private fun SettlementDoneScreen(vm: ExpenseViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("✓", fontSize = 72.sp, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.settlement_saved), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.written_to_row, vm.savedRow, vm.setup?.layout?.tab.orEmpty()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = vm::newSettlement) { Text(stringResource(R.string.add_another_settlement)) }
        TextButton(onClick = { vm.open(Flow.Recent) }) { Text(stringResource(R.string.action_check_in_sheet)) }
        TextButton(onClick = { vm.open(Flow.Expense) }) { Text(stringResource(R.string.back_to_expenses)) }
    }
}

// ---------------------------------------------------------------- Recent (view-only)

@Composable
private fun RecentScreen(vm: ExpenseViewModel) {
    val data = vm.recent
    if (data == null && vm.recentLoading) {
        Busy(stringResource(R.string.busy_loading_recent))
        return
    }
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.recent_help, vm.setup?.layout?.tab.orEmpty()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (vm.recentLoading) {
                CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = vm::refreshRecent) { Text(stringResource(R.string.action_refresh)) }
            }
        }
        vm.recentError?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
        if (data == null) return@ScreenColumn

        Text(stringResource(R.string.recent_expenses), style = MaterialTheme.typography.titleMedium)
        if (data.expenses.isEmpty()) EmptyNote(stringResource(R.string.recent_no_expenses))
        data.expenses.forEach { e ->
            RecentCard(
                headline = e.amount,
                subtitle = listOf(e.description, e.category).filter { it.isNotBlank() }.joinToString(" · "),
                lines = listOfNotNull(
                    stringResource(R.string.recent_paid_by, e.payer, e.date),
                    e.sharedWith.takeIf { it.isNotEmpty() }
                        ?.let { stringResource(R.string.recent_split_between, it.joinToString(", ")) },
                ),
                row = e.row,
                justAdded = e.row == vm.lastExpenseRow,
            )
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(stringResource(R.string.recent_settlements), style = MaterialTheme.typography.titleMedium)
        if (data.settlements.isEmpty()) EmptyNote(stringResource(R.string.recent_no_settlements))
        data.settlements.forEach { st ->
            RecentCard(
                headline = st.amount,
                subtitle = "${st.payor} → ${st.payee}",
                lines = listOfNotNull(st.date.takeIf { it.isNotBlank() }),
                row = st.row,
                justAdded = st.row == vm.lastSettlementRow,
            )
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RecentCard(headline: String, subtitle: String, lines: List<String>, row: Int, justAdded: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(headline, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (justAdded) {
                    Text(
                        stringResource(R.string.recent_just_added),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (subtitle.isNotBlank()) Text(subtitle, fontWeight = FontWeight.Medium)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text(
                stringResource(R.string.recent_row, row),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
        Text(stringResource(R.string.expense_saved), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.written_to_row, vm.savedRow, vm.setup?.layout?.tab.orEmpty()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = vm::newExpense) { Text(stringResource(R.string.add_another)) }
        TextButton(onClick = { vm.open(Flow.Recent) }) { Text(stringResource(R.string.action_check_in_sheet)) }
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
        Text(stringResource(R.string.something_went_wrong), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(vm.errorMessage?.asString().orEmpty(), color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(24.dp))
        Button(onClick = vm::retry) { Text(stringResource(R.string.action_retry)) }
    }
}

// ---------------------------------------------------------------- Sheet picker

/**
 * Lets the user connect a Google Sheet by pasting its link, shows the permission
 * status of every sheet connected so far, and lets them pick any sheet that
 * currently has confirmed edit access to go send expenses to it.
 */
@Composable
fun SheetPickerScreen(vm: SheetsViewModel) {
    Scaffold(
        topBar = { CenterAlignedTopAppBar(title = { Text(stringResource(R.string.connect_sheet_title)) }) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            ScreenColumn {
                Text(
                    stringResource(R.string.connect_sheet_help),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = vm.urlInput,
                    onValueChange = { vm.urlInput = it },
                    label = { Text(stringResource(R.string.label_sheet_link)) },
                    singleLine = true,
                    isError = vm.addError != null,
                    supportingText = vm.addError?.let { { Text(it.asString()) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = vm::addSheet, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_add_sheet))
                }

                if (vm.entries.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(stringResource(R.string.your_sheets), style = MaterialTheme.typography.titleMedium)
                    vm.entries.forEach { entry -> SheetRow(entry, vm) }
                }
            }
        }
    }
}

@Composable
private fun SheetRow(entry: SheetEntry, vm: SheetsViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.title, fontWeight = FontWeight.Medium)
            StatusLine(entry)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (entry.status) {
                    AccessStatus.GRANTED ->
                        Button(onClick = { vm.select(entry.id) }) { Text(stringResource(R.string.action_use_sheet)) }
                    AccessStatus.CHECKING -> {}
                    else ->
                        OutlinedButton(onClick = { vm.refresh(entry.id) }) { Text(stringResource(R.string.action_recheck)) }
                }
                TextButton(onClick = { vm.forget(entry.id) }) { Text(stringResource(R.string.action_remove)) }
            }
        }
    }
}

@Composable
private fun StatusLine(entry: SheetEntry) {
    val (label, color) = when (entry.status) {
        AccessStatus.CHECKING -> stringResource(R.string.status_checking) to MaterialTheme.colorScheme.onSurfaceVariant
        AccessStatus.GRANTED -> stringResource(R.string.status_granted) to MaterialTheme.colorScheme.primary
        AccessStatus.VIEW_ONLY -> stringResource(R.string.status_view_only) to MaterialTheme.colorScheme.tertiary
        AccessStatus.NOT_SHARED -> stringResource(R.string.status_not_shared) to MaterialTheme.colorScheme.error
        AccessStatus.ERROR -> (entry.detail?.let { stringResource(R.string.status_error_detail, it) } ?: stringResource(R.string.status_error)) to MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (entry.status == AccessStatus.CHECKING) {
            CircularProgressIndicator(Modifier.height(14.dp).width(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, color = color, style = MaterialTheme.typography.bodyMedium)
    }
    if (entry.lastCheckedMillis > 0) {
        Text(
            stringResource(R.string.last_checked, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(entry.lastCheckedMillis))),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
