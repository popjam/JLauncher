# Money in and transfers (moderate, one thread: PC orchestrator; build and device check on the Mac)

Worktree on the PC: `~/jl-money`. Updates steps: spec, opinion, read, subs, assistant, test, release.

## What was found
- `Spending.record` reads CommBank and Google Wallet. CommBank money in is dropped (`SKIP`), everything with a word like
  paid, payment, debit or transaction counts as a purchase, so a transfer alert would have counted as spending.
- The phone's last 88 CommBank purchases all read "$X spent at SHOP on CATEGORY." No money-in or transfer alert has been
  kept anywhere, and CommBank publishes no wording. It says alerts exist for card use, money in, direct debits and BPAY,
  set per account with a minimum amount (Accounts › the account › Manage › Transaction notifications).
- Notification keys differ per alert; one alert can be shown again with the same key.

## Decisions
- `helper/MoneyAlerts.kt` (pure, tested) reads one CommBank text into a direction, amount, kind and other party:
  1. Codes (NetCode) and declined, failed or cancelled payments: ignored, never kept.
  2. "$X spent at": a purchase, whatever words the shop's name has.
  3. Future, requested, promotional or balance wording: unrecognised.
  4. Clearly between his own accounts (from your … to your …, between your accounts, to/from savings): `own`.
  5. In (received, deposited, credited, paid you, refund, interest…) or sent (you sent, transferred, paid to, direct
     debit, BPAY…). Both without a clear subject: unrecognised.
  6. Purchase only with card evidence (spent, purchase, charged, withdrawn, "at SHOP", card). Vaguer wording that used to
     count as a purchase is now unrecognised, so it can't change the weekly limit.
  7. Anything else with an amount: unrecognised.
- `helper/MoneyMoves.kt` keeps them in the `spending` prefs under `moves` (so they are in the backup), 400 days, the last
  60 unrecognised. Nothing else reads them: no total, stat, limit or Defensive mode number changes. Runs of 3+ digits
  outside amounts and email addresses are masked before saving. Refunds are money in, and don't lower spending (as now).
- Twice: same key and amount within a week, or the same amount, direction and nearby time (5 min) with another wording =
  one. A sent payment and a Google Wallet purchase of the same amount within 15 min = the purchase only.
- An in and an out of the same amount within 10 min stay counted; the assistant's list points them out as perhaps his own
  accounts.
- By hand: ops `money.move.add|edit|delete` with undo. Correcting an unrecognised alert gives it a direction. A deleted
  or corrected one isn't brought back by its notification.
- PC: `money moves [--days 30]` lists totals, money in, sent, own and unrecognised; `move-add`, `move-edit`,
  `move-delete`. `spending` masks card digits.
- Subscriptions: two amounts at one shop already stay apart. A price change dropped the subscription until the new price
  had repeated: now the one charge from that shop near the due date within 25% carries it on (not when several fit).
- No page on the phone (not asked for). No new listener, timer or permission.

## Needs James
Nothing to build it. Afterwards: money in, direct debits and BPAY alerts on for both accounts, lowest minimum amount.
