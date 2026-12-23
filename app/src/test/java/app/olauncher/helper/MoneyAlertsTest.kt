package app.olauncher.helper

import app.olauncher.helper.MoneyAlerts.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyAlertsTest {

    private fun check(text: String, direction: Direction?, cents: Long? = null, kind: String? = null, who: String? = null) {
        val read = MoneyAlerts.read(text)
        assertEquals(text, direction, read?.direction)
        cents?.let { assertEquals(text, it, read?.cents) }
        kind?.let { assertEquals(text, it, read?.kind) }
        who?.let { assertEquals(text, it, read?.who) }
    }

    @Test
    fun cardPurchasesStayPurchases() {
        check("CommBank · \$12.50 spent at Woolworths on Groceries.", Direction.PURCHASE, 1250)
        check("CommBank · \$12.45 spent at eBay on Shopping. So far this month you've spent \$312.40 on Shopping.", Direction.PURCHASE, 1245)
        check("CommBank · \$8.00 spent at Refund Coffee Deposit Bar on Eating Out.", Direction.PURCHASE, 800)
        check("CommBank · \$8.00 spent at Win a Chance on Entertainment.", Direction.PURCHASE, 800)
        check("Purchase of \$20.00 at Coles", Direction.PURCHASE, 2000)
        check("You paid \$20.00 at Coles", Direction.PURCHASE, 2000)
        check("\$60.00 cash withdrawn at ANZ ATM", Direction.PURCHASE, 6000)
    }

    @Test
    fun moneyIn() {
        check("You've received \$111.00 from Services Australia. Available balance: \$1,222.00.", Direction.IN, 11100, "centrelink", "Services Australia")
        check("CommBank · \$111.00 was deposited into your Smart Access account by CENTRELINK", Direction.IN, 11100, "centrelink", "CENTRELINK")
        check("Direct credit of \$111.00 into Smart Access", Direction.IN, 11100, "deposit")
        check("Alex Smith paid you \$20.00 via PayID", Direction.IN, 2000, "transfer", "Alex Smith")
        check("Alex sent \$20.00 to your account", Direction.IN, 2000, "transfer", "Alex")
        check("You received \$1,234.56 from Alex into your savings account", Direction.IN, 123456, who = "Alex")
        check("Money in · \$50 from Alex for dinner", Direction.IN, 5000, who = "Alex")
        check("Refund of \$9.99 from Steam", Direction.IN, 999, "refund", "Steam")
        check("Refund for \$12.45 spent at Uber", Direction.IN, 1245, "refund")
        check("You've been paid \$500.00. Salary from Acme", Direction.IN, 50000, "pay", "Acme")
        check("Your balance is \$900.00 after \$50.00 was deposited", Direction.IN, 5000)
        check("You've got \$50.00 from Alex", Direction.IN, 5000, who = "Alex")
        check("Deposit received · \$50.00 from Alex", Direction.IN, 5000, who = "Alex")
        check("\$50.00 was paid into your account by Alex", Direction.IN, 5000, who = "Alex")
        check("Interest of \$1.20 paid", Direction.IN, 120, "interest")
    }

    @Test
    fun moneySent() {
        check("You sent \$20.00 to Alex Smith", Direction.SENT, 2000, "transfer", "Alex Smith")
        check("You've paid \$35.50 to Sam via PayID", Direction.SENT, 3550, "transfer", "Sam")
        check("Your payment of \$80.00 to Telstra was successful", Direction.SENT, 8000, "payment", "Telstra")
        check("Your scheduled payment of \$80.00 to Telstra has been made", Direction.SENT, 8000, "payment", "Telstra")
        check("Direct debit of \$15.99 to Netflix", Direction.SENT, 1599, "direct debit", "Netflix")
        check("A direct debit of \$15.99 came out of your Smart Access account for Netflix", Direction.SENT, 1599, "direct debit")
        check("BPAY payment of \$120.00 to Sydney Water", Direction.SENT, 12000, "bpay", "Sydney Water")
        check("\$15.99 debited from your account by AGL", Direction.SENT, 1599, "payment", "AGL")
        check("Money out · \$20.00 direct debit to AGL", Direction.SENT, 2000, "direct debit", "AGL")
        check("\$100.00 withdrawn from your account", Direction.SENT, 10000, "withdrawal")
        check("\$50 transferred to Alex", Direction.SENT, 5000, "transfer", "Alex")
        check("\$50 paid to Bob from Savings", Direction.SENT, 5000, who = "Bob")
    }

    @Test
    fun betweenOwnAccounts() {
        check("\$50.00 transferred from your Smart Access account to your NetBank Saver", Direction.OWN, 5000)
        check("Transfer of \$50.00 between your accounts", Direction.OWN, 5000)
        check("You transferred \$50.00 to your savings account", Direction.OWN, 5000)
        check("\$50.00 transferred to GoalSaver", Direction.OWN, 5000)
    }

    @Test
    fun notMovedYetOrUnclear() {
        check("Your direct debit of \$15.99 to Netflix is due tomorrow", Direction.UNKNOWN, 1599)
        check("Alex requested \$20.00 from you", Direction.UNKNOWN)
        check("\$50.00 will be deposited into your account on Thursday", Direction.UNKNOWN)
        check("Get a \$20 bonus when \$100 is deposited", Direction.UNKNOWN)
        check("Your statement for \$310.00 is ready", Direction.UNKNOWN)
        check("Your account is overdrawn by \$5.00", Direction.UNKNOWN)
        check("Transaction of \$5.00", Direction.UNKNOWN)
        check("We've received your payment of \$50.00", Direction.UNKNOWN)
    }

    @Test
    fun codesAndFailuresAreNotKept() {
        check("NetCode 123456 to pay \$50.00 to Alex", null)
        check("Your payment of \$20.00 was declined", null)
        check("Your transfer of \$20.00 to Alex couldn't be made", null)
        check("Your transfer of \$20.00 to Alex couldn’t be made", null)
        check("Welcome to the app", null)
    }

    @Test
    fun numbersAreHidden() {
        assertEquals("\$1,234.56 to Alex •• ref Rent", MoneyAlerts.mask("\$1,234.56 to Alex 062-000 12345678 ref Rent"))
        listOf("\$5.00 from 0412 345 678", "\$5.00 from sam@example.com", "\$5.00 on card ••12", "\$5.00 on card xx12", "\$5.00 card ending 12", "\$5.00 card ending in 1234").forEach {
            val masked = MoneyAlerts.mask(it)
            assertTrue(masked, masked.startsWith("\$5.00 "))
            assertFalse(masked, masked.drop(5).any(Char::isDigit) || "@" in masked)
        }
        assertEquals("Shop 1234 · \$5.00 with Visa ••", MoneyAlerts.maskCard("Shop 1234 · \$5.00 with Visa ••9876"))
        assertNull(MoneyAlerts.read("\$5.00 sent to 0412 345 678")?.who?.firstOrNull(Char::isDigit))
    }
}
