package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.EmptyState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

data class RuleItem(val rule: RecurringRule, val category: Category?)

internal fun List<RecurringRule>.toRuleItems(categories: List<Category>): List<RuleItem> {
    val byId = categories.associateBy { it.id }
    return map { RuleItem(it, byId[it.categoryId]) }
}

class RecurringViewModel(personal: PersonalRepository, planning: PlanningRepository) : ViewModel() {
    /** Null until the first data arrives. */
    val rules: StateFlow<List<RuleItem>?> =
        combine(planning.rules, personal.categories) { rules, categories -> rules.toRuleItems(categories) }
            .stateIn(viewModelScope, whileVisible, null)
}

@Composable
fun RecurringScreen(
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    viewModel: RecurringViewModel = koinViewModel(),
) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.recurring), onClose) {
        if (rules?.isEmpty() == true) {
            EmptyState(
                icon = UiR.drawable.ic_calendar,
                title = stringResource(R.string.recurring_empty_title),
                message = stringResource(R.string.recurring_empty_message),
            )
        }
        for (item in rules.orEmpty()) RuleRow(item, onClick = { onOpen(item.rule.id) })
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Text(stringResource(R.string.recurring_add))
        }
    }
}

@Composable
internal fun RuleRow(item: RuleItem, onClick: () -> Unit) {
    val rule = item.rule
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(item.category)
        Column(Modifier.weight(1f)) {
            Text(rule.title, style = MaterialTheme.typography.bodyLarge)
            val next = if (rule.isFinished) stringResource(R.string.recurring_finished) else dayLabel(rule.nextDue)
            Text(
                text = "$next · ${stringResource(rule.repeat.label)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        AmountText(rule.amountPaise, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Asks whether an entry that is due should be added. */
@Composable
internal fun DueCard(rule: RecurringRule, onAdd: () -> Unit, onSkip: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(colors.secondaryContainer, colors.onSecondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.due_title, rule.title),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    AmountText(rule.amountPaise, style = MaterialTheme.typography.bodyLarge)
                    Text(dayLabel(rule.nextDue), style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = onSkip) { Text(stringResource(R.string.due_skip)) }
                Button(onClick = onAdd) { Text(stringResource(R.string.due_add)) }
            }
        }
    }
}
