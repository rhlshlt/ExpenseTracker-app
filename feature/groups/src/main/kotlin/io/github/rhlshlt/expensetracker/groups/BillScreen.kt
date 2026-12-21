package io.github.rhlshlt.expensetracker.groups

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.ItemKind
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.personal.ChoiceChip
import io.github.rhlshlt.expensetracker.personal.EditorScaffold
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Part of the expense form, on a screen of its own because a bill needs the room. */
@Composable
internal fun BillScreen(state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    BackHandler(onBack = viewModel::closeBill)
    EditorScaffold(
        title = stringResource(R.string.bill_title),
        onClose = viewModel::closeBill,
        onSave = viewModel::finishBill,
        deleteLabel = null,
        onDelete = {},
        saveLabel = stringResource(R.string.bill_done),
    ) {
        for ((index, item) in state.items.withIndex()) {
            ItemCard(index + 1, item, state, viewModel)
        }
        OutlinedButton(onClick = viewModel::addItem, Modifier.fillMaxWidth()) {
            Icon(painterResource(UiR.drawable.ic_add), contentDescription = null)
            Text(stringResource(R.string.item_add), Modifier.padding(start = 8.dp))
        }
        Extras(state, viewModel)
        Result(state, viewModel)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemCard(number: Int, item: ItemInput, state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    var hasPortions by rememberSaveable(item.id) { mutableStateOf(item.portions.values.any { it > 1 }) }
    val name = item.name.ifBlank { stringResource(R.string.item_number, number) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = item.name,
                    onValueChange = { viewModel.changeItem(item.id) { old -> old.copy(name = it.take(60)) } },
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.item_number, number)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    singleLine = true,
                )
                IconButton(onClick = { viewModel.removeItem(item.id) }) {
                    Icon(painterResource(UiR.drawable.ic_delete), stringResource(R.string.item_remove, name))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.item_price), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                NumberField(item.amount, stringResource(R.string.item_price_of, name), "₹") {
                    viewModel.changeItem(item.id) { old -> old.copy(amount = it) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (member in state.members) {
                    ChoiceChip(memberName(member), member.id in item.portions, { viewModel.toggleEater(item.id, member.id) })
                }
                if (state.members.any { it.id !in item.portions }) {
                    TextButton(onClick = { viewModel.chooseEveryone(item.id) }) { Text(stringResource(R.string.item_everyone)) }
                }
            }
            if (item.portions.size > 1) {
                if (hasPortions) {
                    for (member in state.members.filter { it.id in item.portions }) Portions(member, item, name, viewModel)
                } else {
                    TextButton(onClick = { hasPortions = true }) { Text(stringResource(R.string.item_unequal)) }
                }
            }
            val problem = when {
                !state.showBillProblems -> null
                item.paise == null -> R.string.item_no_price
                item.portions.isEmpty() -> R.string.item_nobody
                else -> null
            }
            if (problem != null) Text(stringResource(problem), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Portions(member: Member, item: ItemInput, itemName: String, viewModel: SharedExpenseViewModel) {
    val person = memberName(member)
    val count = item.portions[member.id] ?: 1
    fun set(value: Int) = viewModel.changeItem(item.id) { it.copy(portions = it.portions + (member.id to value)) }
    MemberRow(member) {
        OutlinedButton(
            onClick = { set(count - 1) },
            enabled = count > 1,
        ) { StepText("−", stringResource(R.string.portion_less, person, itemName)) }
        Text("$count", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { set(count + 1) }, enabled = count < MAX_PORTIONS) {
            StepText("+", stringResource(R.string.portion_more, person, itemName))
        }
    }
}

/** A plain sign to look at, and a full sentence for screen readers. */
@Composable
private fun StepText(sign: String, description: String) =
    Text(sign, Modifier.semantics { contentDescription = description })

@Composable
private fun Extras(state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.bill_extras),
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(stringResource(R.string.bill_extras_details), color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((kind, label) in extraLabels) {
            val text = stringResource(label)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                NumberField(state.extras[kind].orEmpty(), text, if (kind == ItemKind.Discount) "−₹" else "₹") { viewModel.setExtra(kind, it) }
            }
        }
    }
}

private val extraLabels = listOf(
    ItemKind.Tax to R.string.bill_tax,
    ItemKind.Tip to R.string.bill_tip,
    ItemKind.Discount to R.string.bill_discount,
)

@Composable
private fun Result(state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(stringResource(R.string.bill_total), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            AmountText(state.billPaise, style = MaterialTheme.typography.titleMedium)
        }
        for (share in state.billShares.orEmpty()) {
            Row {
                Text(memberName(state.members.find { it.id == share.memberId }), Modifier.weight(1f))
                AmountText(share.paise)
            }
        }
        // Only worth mentioning when the user typed a total that says something else.
        val total = state.totalPaise
        if (total != null && state.billPaise > 0 && !state.isTotalFromBill) {
            LeftText(state.leftToSplit, isPercent = false, state.showBillProblems)
            if (state.leftToSplit != 0L) {
                TextButton(onClick = viewModel::useBillTotal) {
                    Text(stringResource(R.string.bill_use_total, formatRupees(state.billPaise)))
                }
            }
        }
    }
}

private const val MAX_PORTIONS = 20
