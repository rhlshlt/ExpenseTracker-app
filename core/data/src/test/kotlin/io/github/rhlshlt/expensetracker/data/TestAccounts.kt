package io.github.rhlshlt.expensetracker.data

import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType

/** Every user starts with Cash and UPI; most tests are about Cash. */
internal fun List<Account>.cash(): Account = single { it.type == AccountType.Cash }
