package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wording is the banks' own. Every number and name in it is made up. */
class BankMessageTest {

    private val today = LocalDate.of(2026, 12, 19)

    private val creditCard = "Spent INR 1,824.50 \nusing Alpha Bank Credit Card no. XX0123 on 07-11-26 07:42:09 IST at \nTESTSHOP. \n" +
        "Avl limit: INR 200000.10. Not you? SMS BLOCK 0123 to +919000000001."
    private val cardByUpi = "Txn Rs.80.00\nOn Beta Bank Card 4321\nAt *1111@ybl \nby UPI 600000000001\nOn 13-12\nNot You?\n" +
        "Call 18000000000/SMS BLOCK CC 4321 to 7000000000"
    private val account = "Gamma Bank Acct XX789 debited for Rs 854.00 on 08-Nov-26; TEST FILLING S credited. UPI:600000000002. " +
        "Call 18000000 for dispute. SMS BLOCK 789 to 9000000000."

    private val withoutDigits = "Your txn of ₹1,250.00 at TEST SHOP MAIN ROAD on your Delta Bank Blue credit card earned you 10% back! " +
        "Not you? Call 18000000000. - Delta Bank"

    private fun read(text: String, today: LocalDate = this.today) = readBankMessage(text, today).copy(id = "")

    @Test
    fun `reads a credit card payment`() = assertEquals(
        BankMessage("", EntryType.Expense, 1_824_50, "TESTSHOP", "0123", LocalDate.of(2026, 11, 7)),
        read(creditCard),
    )

    @Test
    fun `reads a card payment by UPI, with a date without a year`() = assertEquals(
        BankMessage("", EntryType.Expense, 80_00, "1111@ybl", "4321", LocalDate.of(2026, 12, 13)),
        read(cardByUpi),
    )

    @Test
    fun `reads an account payment, where the shop was credited and not the user`() = assertEquals(
        BankMessage("", EntryType.Expense, 854_00, "TEST FILLING S", "789", LocalDate.of(2026, 11, 8)),
        read(account),
    )

    @Test
    fun `reads a card payment that names neither the digits nor the date`() {
        assertEquals(BankMessage("", EntryType.Expense, 1_250_00, "TEST SHOP MAIN ROAD"), read(withoutDigits))
        assertTrue(isPaymentAlert(withoutDigits))
        assertFalse(isPaymentAlert("I paid Rs 500 with your credit card"))
    }

    @Test
    fun `reads a UPI AutoPay payment`() = assertEquals(
        BankMessage("", EntryType.Expense, 1_499_00, "TESTFLIX MEDIA", "789", LocalDate.of(2026, 11, 8)),
        read("Rs 1499.00 successfully debited from Gamma Bank XX789 on 08-Nov-26 towards TESTFLIX MEDIA via UPI AutoPay mandate . RRN: 600000000004"),
    )

    @Test
    fun `the same words on another day are another payment, if nothing else tells them apart`() {
        val id = readBankMessage(withoutDigits, today).id
        assertEquals(id, readBankMessage(withoutDigits, today).id)
        assertNotEquals(id, readBankMessage(withoutDigits, today.plusDays(1)).id)
    }

    @Test
    fun `a date without a year is never in the future`() =
        assertEquals(LocalDate.of(2026, 12, 13), read(cardByUpi, LocalDate.of(2027, 1, 2)).date)

    @Test
    fun `a message with a one-time password is ignored`() {
        val messages = listOf(
            "123456 is your OTP for a payment of Rs 500.00 at TESTSHOP. Do not share it.",
            "OTP for txn of INR 500.00 at TESTSHOP on card XX0123 is 123456. Valid for 10 minutes.",
            "Your one-time password is: 1234",
        )
        for (message in messages) assertEquals(message, BankMessage("", isOneTimePassword = true), read(message))
    }

    @Test
    fun `a warning about passwords does not hide a payment`() =
        assertEquals(854_00L, read("$account Never share your OTP with anyone.").amountPaise)

    @Test
    fun `a balance is not mistaken for the payment`() {
        assertEquals(25_00L, read("Avl bal: Rs 9,000.00. Rs 25 debited from A/c XX789").amountPaise)
        assertNull(read("Avl bal in A/c XX789 is Rs 9,000.00").amountPaise)
    }

    @Test
    fun `an announced or requested payment has not happened`() {
        assertNull(read("Rs 499.00 will be debited from A/c XX789 on 20-12-26 for TESTFLIX").type)
        assertNull(read("TEST SHOP has requested Rs 250.00 from you. Pay from A/c XX789").type)
    }

    @Test
    fun `nothing is guessed from other texts`() {
        for (text in listOf("", "Meet me at the station on 13-12", "Call 18000000000")) {
            assertEquals(text, BankMessage(""), read(text))
        }
    }

    @Test
    fun `the same message is recognised even if its line breaks differ`() {
        val id = readBankMessage(cardByUpi, today).id
        assertEquals(id, readBankMessage(cardByUpi.replace("\n", "  \n") + "\n", today.plusDays(3)).id)
        assertNotEquals(id, readBankMessage(cardByUpi.replace("600000000001", "600000000003"), today).id)
    }

    @Test
    fun `accounts match on the digits both sides show`() {
        assertTrue(hasSameLastDigits("5789", "789"))
        assertTrue(hasSameLastDigits("789", "5789"))
        assertFalse(hasSameLastDigits("5789", "780"))
        assertFalse(hasSameLastDigits(null, "789"))
        assertFalse(hasSameLastDigits("", "789"))
    }
}
