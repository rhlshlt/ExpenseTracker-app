package io.github.rhlshlt.expensetracker.personal

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import io.github.rhlshlt.expensetracker.domain.LoanPartKind
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.ui.AmountText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** An entry together with the things it refers to, ready to show in a list. */
data class EntryItem(
    val entry: Entry,
    val category: Category?,
    val account: Account?,
    val toAccount: Account?,
)

internal fun List<Entry>.toItems(accounts: List<Account>, categories: List<Category>): List<EntryItem> {
    val accountsById = accounts.associateBy { it.id }
    val categoriesById = categories.associateBy { it.id }
    return map {
        EntryItem(
            entry = it,
            category = categoriesById[it.categoryId],
            account = accountsById[it.accountId],
            toAccount = accountsById[it.toAccountId],
        )
    }
}

@Composable
internal fun EntryRow(item: EntryItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val entry = item.entry
    val group = entry.group
    val kind = item.category?.let { categoryName(it) } ?: stringResource(entry.shownType.label)
    val title = loanEntryTitle(entry) ?: when (group?.kind) {
        GroupPartKind.Paid -> stringResource(R.string.entry_settled_out, entry.description)
        GroupPartKind.Received -> stringResource(R.string.entry_settled_in, entry.description)
        GroupPartKind.Expense, null -> entry.description.ifEmpty { kind }
    }
    val accounts = listOfNotNull(item.account?.name, item.toAccount?.name).joinToString(" → ")
    val details = listOfNotNull(
        stringResource(R.string.entry_type_refund).takeIf { entry.type == EntryType.Refund },
        if (entry.loan != null) stringResource(R.string.loans) else kind.takeIf { entry.description.isNotEmpty() },
        group?.groupName,
        accounts.ifEmpty { null },
        group?.takeIf { it.paidPaise > 0 }?.let { stringResource(R.string.entry_you_paid, formatRupees(it.paidPaise)) },
        entry.tags.joinToString(" ") { "#$it" }.ifEmpty { null },
    ).joinToString(" · ")

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(item.category)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = details,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        // Money coming in is marked with a plus sign as well as a colour.
        val isIncoming = entry.type == EntryType.Income || entry.type == EntryType.Refund
        AmountText(
            // The share, even when it is zero because the user only paid for others.
            paise = if (group?.kind == GroupPartKind.Expense) group.sharePaise else entry.amountPaise,
            style = MaterialTheme.typography.bodyLarge.copy(
                color = if (isIncoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            ),
            showPlus = isIncoming,
        )
    }
}

/** What happened with borrowed or lent money, such as "Borrowed from Sam". Null for other entries. */
@Composable
internal fun loanEntryTitle(entry: Entry): String? {
    val text = when (entry.loan?.kind) {
        null -> return null
        LoanPartKind.Borrowed -> R.string.loan_borrowed_from
        LoanPartKind.Lent -> R.string.loan_lent_to
        LoanPartKind.Repaid -> R.string.loan_returned_to
        LoanPartKind.Received -> R.string.loan_returned_by
        LoanPartKind.Lost -> R.string.loan_not_returned_by
        LoanPartKind.Kept -> R.string.loan_not_returned_to
    }
    return stringResource(text, entry.description)
}

/** Without a category it is a transfer. */
@Composable
fun CategoryBadge(category: Category?) = RoundIcon(
    icon = category?.let { categoryIcon(it.icon) } ?: UiR.drawable.ic_transfer,
    color = category?.let { categoryColor(it.color) } ?: MaterialTheme.colorScheme.outline,
)

@Composable
fun RoundIcon(@DrawableRes icon: Int, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp), tint = Color.White)
    }
}

/** "Today", "Yesterday", "Tomorrow", or a short date in the user's language. */
@Composable
fun dayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> stringResource(R.string.today)
    today.minusDays(1) -> stringResource(R.string.yesterday)
    today.plusDays(1) -> stringResource(R.string.tomorrow)
    else -> {
        val locale = LocalConfiguration.current.locales[0]
        val parts = if (date.year == today.year) "EEEdMMM" else "EEEdMMMyyyy"
        date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale))
    }
}

internal val EntryType.label: Int
    get() = when (this) {
        EntryType.Expense -> R.string.entry_type_expense
        EntryType.Income -> R.string.entry_type_income
        EntryType.Refund -> R.string.entry_type_refund
        EntryType.Transfer -> R.string.entry_type_transfer
    }

internal val AccountType.label: Int
    get() = when (this) {
        AccountType.Cash -> R.string.account_type_cash
        AccountType.Bank -> R.string.account_type_bank
        AccountType.Upi -> R.string.account_type_upi
        AccountType.Wallet -> R.string.account_type_wallet
        AccountType.Credit -> R.string.account_type_credit
    }

internal val AccountType.icon: Int
    get() = when (this) {
        AccountType.Cash -> UiR.drawable.ic_account_cash
        AccountType.Bank -> UiR.drawable.ic_account_bank
        AccountType.Upi -> UiR.drawable.ic_account_upi
        AccountType.Wallet -> UiR.drawable.ic_account_wallet
        AccountType.Credit -> UiR.drawable.ic_account_credit
    }
