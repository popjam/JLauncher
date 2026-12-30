import Foundation
import LockdownCore

var failures = 0
func check(_ ok: Bool, _ what: String, line: Int = #line) {
    if !ok { failures += 1; print("FAIL line \(line): \(what)") }
}
func eq<T: Equatable>(_ a: T, _ b: T, line: Int = #line) { check(a == b, "\(a) != \(b)", line: line) }

// --- Sites (phone: LimitsTest) ---
eq(Sites.host("https://www.reddit.com/r/android?x=1"), "reddit.com")
eq(Sites.host("m.youtube.com/watch"), "youtube.com")
eq(Sites.host("news.ycombinator.com"), "news.ycombinator.com")
eq(Sites.host("Example.com:8080/"), "example.com")
eq(Sites.host("reddit.com."), "reddit.com")
eq(Sites.host("reddit.com. Search or enter address"), "reddit.com")
eq(Sites.host("search words here"), nil)
eq(Sites.host("localhost"), nil)
eq(Sites.host(""), nil)
check(Sites.matches("reddit.com", "reddit.com"), "exact")
check(Sites.matches("old.reddit.com", "reddit.com"), "subdomain")
check(!Sites.matches("notreddit.com", "reddit.com"), "notreddit")
check(Sites.matches("reddit.com", "www.reddit.com"), "www site")
check(Sites.matches("np.reddit.com", "reddit.com"), "np")
check(Sites.matches("reddit.co.uk", "reddit.com"), "co.uk")
check(Sites.matches("redditmedia.com", "reddit.com"), "starts with")
check(Sites.matches("i.redd.it", "redd.it"), "redd.it")
check(!Sites.matches("reddtastic.com", "redd.it"), "4-letter names only match exactly")
check(Sites.matches("m.gamespot.co.uk", "gamespot.com"), "gamespot")
check(Sites.matches("mobile.x.com", "x.com"), "x subdomain")
check(!Sites.matches("xbox.com", "x.com"), "short name")
check(Sites.matches("reddit.com.", "reddit.com"), "trailing dot")
check(Sites.matches("youtube-nocookie.com", "youtube.com"), "nocookie")
check(!Sites.matches("redditor.example.com", "reddit.com"), "other domain")
check(!Sites.matches("google.com", "reddit.com"), "unrelated")

// --- Single app locks (phone: AppLocksTest) ---
let lockState = PhoneState(json: ["mac": [:], "appLocks": [
    ["until": 2_000 as Int64, "bundle": "com.hnc.Discord", "sites": ["discord.com"], "tv": NSNull()],
    ["until": 5_000 as Int64, "bundle": NSNull(), "sites": ["discord.com", "discordapp.com"], "tv": "Discord"],
    ["until": 500 as Int64, "bundle": "com.old.App", "sites": [], "tv": NSNull()],
]])!
eq(lockState.appLocks.count, 3)
eq(AppLock.bundles(lockState.appLocks, at: 1_000), ["com.hnc.Discord"])
eq(AppLock.sites(lockState.appLocks, at: 1_000), ["discord.com", "discordapp.com"])
eq(AppLock.sites(lockState.appLocks, at: 3_000), ["discord.com", "discordapp.com"])
eq(AppLock.bundles(lockState.appLocks, at: 3_000), [])
eq(AppLock.until(lockState.appLocks, host: "www.discord.com", at: 1_000), 5_000)
eq(AppLock.until(lockState.appLocks, bundle: "com.hnc.Discord", at: 1_000), 2_000)
eq(AppLock.until(lockState.appLocks, bundle: "com.old.App", at: 1_000), nil)
eq(lockState.appLocks[1].tv, "Discord")
eq(lockState.appLocks[1].bundle, nil)
let keyedLocks = PhoneState(json: ["mac": [:], "appLocks": ["1": ["until": 9 as Int64, "sites": ["0": "b.com"]], "0": ["until": 7 as Int64, "bundle": "a"]]])!
eq(keyedLocks.appLocks.map(\.until), [7, 9])
eq(keyedLocks.appLocks[1].sites, ["b.com"])
eq(PhoneState(json: ["mac": [:]])!.appLocks, [])

// --- Password (phone: PasswordHelper) ---
eq(Password.hash("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
check(Password.verify("abc", hash: Password.hash("abc")), "verify")
check(!Password.verify("", hash: ""), "no password set")

// --- Schedules ---
var cal = Calendar(identifier: .gregorian)
cal.timeZone = TimeZone(identifier: "Europe/London")!
func date(_ s: String) -> Date { // "2026-11-16 22:30" (a Monday)
    let f = DateFormatter(); f.calendar = cal; f.timeZone = cal.timeZone; f.dateFormat = "yyyy-MM-dd HH:mm"; return f.date(from: s)!
}
let monday = 0b0000001
let overnight = Schedule(days: monday, start: 22 * 60, end: 7 * 60)
check(overnight.covers(date("2026-11-16 22:30"), calendar: cal), "Monday evening")
check(overnight.covers(date("2026-11-17 06:59"), calendar: cal), "Tuesday morning after")
check(!overnight.covers(date("2026-11-17 07:00"), calendar: cal), "ends at 7")
check(!overnight.covers(date("2026-11-16 06:00"), calendar: cal), "not Monday morning")
eq(overnight.endAfter(date("2026-11-16 22:30"), calendar: cal), date("2026-11-17 07:00"))
let sunday = Schedule(days: 0b1000000, start: 0, end: 0)
check(sunday.covers(date("2026-11-22 12:00"), calendar: cal), "Sunday all day")
check(!sunday.covers(date("2026-11-21 12:00"), calendar: cal), "not Saturday")
check(Schedule(days: monday, start: 540, end: 1020).covers(date("2026-11-16 09:00"), calendar: cal), "day window")
eq(Schedule.parse("1:1320:420;bad;127:0:0;0:1:2;1:60:120:2;1:60:120:4"),
   [overnight, Schedule(days: 127, start: 0, end: 0), Schedule(days: 1, start: 60, end: 120, devices: 2)])
eq(overnight.windows(from: date("2026-11-16 12:00"), days: 1, calendar: cal),
   [Window(start: date("2026-11-16 22:00").ms, end: date("2026-11-17 07:00").ms)])

// --- Status: windows that follow on are one lockdown; overlaps don't add up ---
let now = date("2026-11-18 12:00").ms
let hour: Ms = 3_600_000
var phone = PhoneState()
phone.updatedAt = now - 60_000
phone.applied = []
eq(Lockdown.status(phone, now: now), .off)
var p = phone; p.timedUntil = now + hour
eq(Lockdown.status(p, now: now), Status(why: .timed, until: now + hour))
p = phone; p.timedUntil = now - 1
eq(Lockdown.status(p, now: now), .off)
// 22:00–07:00, and 23:00–06:00 inside it: still 07:00
p = phone; p.windows = [Window(start: date("2026-11-18 22:00").ms, end: date("2026-11-19 07:00").ms),
                        Window(start: date("2026-11-18 23:00").ms, end: date("2026-11-19 06:00").ms)]
eq(Lockdown.status(p, now: date("2026-11-18 23:30").ms), Status(why: .schedule, until: date("2026-11-19 07:00").ms))
// A timer running into a window
p.timedUntil = date("2026-11-18 22:30").ms
eq(Lockdown.status(p, now: date("2026-11-18 21:00").ms).until, date("2026-11-19 07:00").ms)
p = phone; p.manual = true
eq(Lockdown.status(p, now: now), Status(why: .manual, until: nil))

// --- The Mac's own requests ---
let start = Command(type: .start, until: 0, at: now)
eq(Lockdown.status(Lockdown.effective(phone: phone, pending: [start], now: now), now: now).why, .manual)
var taken = phone; taken.applied = [start.id]
check(start.applied(by: taken), "applied by id")
// Once done, the phone's state is followed (ended on the phone afterwards)
eq(Lockdown.status(Lockdown.effective(phone: taken, pending: [start], now: now), now: now), .off)
// For the phone only: nothing changes here
eq(Lockdown.status(Lockdown.effective(phone: phone, pending: [Command(type: .start, devices: Devices.phone, until: 0, at: now)], now: now), now: now), .off)
// A phone from before: its single applied id, or its update time
var old = PhoneState(); old.updatedAt = now + 5_000
check(start.applied(by: old), "older phone, newer than the request")
old.appliedCommand = "other"
check(!start.applied(by: old), "older phone, another id")
// Timed start never shortens
p = phone; p.timedUntil = now + 2 * hour
eq(Lockdown.effective(phone: p, pending: [Command(type: .start, until: now + hour, at: now)], now: now).timedUntil, now + 2 * hour)
// Add: from the end of the run, in order
eq(Lockdown.effective(phone: p, pending: [Command(type: .add, ms: hour, at: now)], now: now).timedUntil, now + 3 * hour)
eq(Lockdown.effective(phone: phone, pending: [Command(type: .add, ms: 60_000, at: now)], now: now + 30_000).timedUntil, now + 60_000)
eq(Lockdown.effective(phone: p, pending: [Command(type: .add, ms: hour, at: now), Command(type: .add, ms: hour, at: now + 1)], now: now).timedUntil, now + 4 * hour)
p = phone; p.windows = [Window(start: now - hour, end: now + hour)]
eq(Lockdown.effective(phone: p, pending: [Command(type: .add, ms: 60_000, at: now)], now: now).timedUntil, now + hour + 60_000)
// End clears on and the timer, not windows
p = phone; p.manual = true; p.timedUntil = now + 60_000; p.windows = [Window(start: now - hour, end: now + hour)]
let ended = Lockdown.effective(phone: p, pending: [Command(type: .end, at: now)], now: now)
check(!ended.manual && ended.timedUntil == 0, "end clears")
eq(Lockdown.status(ended, now: now).why, .schedule)
// Day-old requests are dropped
eq(Lockdown.effective(phone: phone, pending: [Command(type: .start, at: now - 25 * hour)], now: now).manual, false)

// --- Breaks ---
p = phone; p.manual = true; p.breaks.minutes = 5; p.breakPool = 15 * 60_000
// The request's length is ignored: a break uses the whole pool
let brk = Command(type: .break, ms: 5 * 60_000, at: now)
let onBreak = Lockdown.effective(phone: p, pending: [brk], now: now)
check(Lockdown.onBreak(onBreak, now: now + 10 * 60_000), "on a break")
check(!Lockdown.onBreak(onBreak, now: now + 16 * 60_000), "break over")
eq(onBreak.breakUntil, now + 15 * 60_000)
eq(onBreak.breakPool, 0)
eq(onBreak.breakLog.count, 1)
let endedBreak = Lockdown.effective(phone: p, pending: [brk, Command(type: .endBreak, at: now + 60_000)], now: now + 60_000)
check(!Lockdown.onBreak(endedBreak, now: now + 61_000), "break ended")
eq(endedBreak.breakLog.first?.end, now + 60_000)
eq(endedBreak.breakPool, 14 * 60_000)
// Another straight after, from what was put back
let again = Lockdown.effective(phone: p, pending: [brk, Command(type: .endBreak, at: now + 60_000), Command(type: .break, at: now + 61_000)], now: now + 61_000)
eq(again.breakUntil, now + 61_000 + 14 * 60_000)
// Not with an empty pool
p.breakPool = 30_000
check(!Lockdown.onBreak(Lockdown.effective(phone: p, pending: [brk], now: now), now: now + 1), "empty pool")

var config = BreakConfig()
eq(Breaks.check(config, pool: 0, now: now, locked: true, breakUntil: 0, calendar: cal), .off)
config.minutes = 5
eq(Breaks.check(config, pool: hour, now: now, locked: false, breakUntil: 0, calendar: cal), .notLocked)
eq(Breaks.check(config, pool: hour, now: now, locked: true, breakUntil: now + 1, calendar: cal), .onBreak(until: now + 1))
eq(Breaks.check(config, pool: 59_999, poolNext: now + 5, now: now, locked: true, breakUntil: 0, calendar: cal), .empty(next: now + 5))
eq(Breaks.check(config, pool: 0, now: now, locked: true, breakUntil: 0, calendar: cal), .empty(next: nil))
eq(Breaks.check(config, pool: 60_000, now: now, locked: true, breakUntil: 0, calendar: cal), .yes)
config.off = [Schedule(days: 127, start: 11 * 60, end: 13 * 60)]
eq(Breaks.check(config, pool: hour, now: now, locked: true, breakUntil: 0, calendar: cal), .offNow(until: date("2026-11-18 13:00").ms))
let decoded = BreakConfig.decode("{\"minutes\":5,\"every\":30,\"cap\":45,\"reset\":true,\"makeUp\":true,\"off\":\"31:60:120\",\"shared\":false,\"challenge\":\"TAPS:100\",\"autoMinutes\":10,\"autoEvery\":90}")
check(decoded.minutes == 5 && decoded.every == 30 && decoded.cap == 45 && decoded.reset && decoded.makeUp && !decoded.shared, "break config")
check(decoded.autoMinutes == 10 && decoded.autoEvery == 90, "auto breaks")
eq(BreakConfig.decode("{\"minutes\":5}").every, 60)
eq(decoded.challenge, Challenge(type: .taps, amount: 100))
eq(decoded.off, [Schedule(days: 31, start: 60, end: 120)])

// The pool counted on from when the phone last sent: 5m each 30m of lockdown
var sent = PhoneState()
sent.manual = true; sent.breaks.minutes = 5; sent.breaks.every = 30
sent.updatedAt = now; sent.breakPool = 2 * 60_000; sent.breakPoolNext = now + 10 * 60_000 // 20m counted already
eq(Breaks.pool(sent, now: now + 5 * 60_000, calendar: cal).pool, 2 * 60_000)
eq(Breaks.pool(sent, now: now + 10 * 60_000, calendar: cal).pool, 7 * 60_000)
eq(Breaks.pool(sent, now: now + 70 * 60_000, calendar: cal).pool, 17 * 60_000)
eq(Breaks.pool(sent, now: now + 70 * 60_000, calendar: cal).next, now + 100 * 60_000)
eq(Lockdown.effective(phone: sent, pending: [], now: now + 40 * 60_000).breakPool, 12 * 60_000)
// Not past the first request the phone hasn't done
eq(Lockdown.effective(phone: sent, pending: [Command(type: .add, ms: hour, at: now + 15 * 60_000)], now: now + 70 * 60_000).breakPool, 7 * 60_000)
// Up to the cap
sent.breaks.cap = 10
eq(Breaks.pool(sent, now: now + 70 * 60_000, calendar: cal).pool, 10 * 60_000)
sent.breaks.cap = 0
// Not once lockdown is off
sent.manual = false; sent.timedUntil = now + 20 * 60_000
eq(Breaks.pool(sent, now: now + 70 * 60_000, calendar: cal).pool, 2 * 60_000)
sent.manual = true
// Not during breaks' times off (11:00 to 13:00; now is in one)
sent.breaks.off = [Schedule(days: 127, start: 11 * 60, end: 13 * 60)]
let offEnds = date("2026-11-18 13:00").ms
eq(Breaks.pool(sent, now: offEnds, calendar: cal).pool, 2 * 60_000)
eq(Breaks.pool(sent, now: offEnds + 10 * 60_000, calendar: cal).pool, 7 * 60_000)
sent.breaks.off = []
// From the end of a break since, from nothing
sent.breakPoolNext = 0; sent.breakUntil = now + 5 * 60_000
eq(Breaks.pool(sent, now: now + 34 * 60_000, calendar: cal).pool, 2 * 60_000)
eq(Breaks.pool(sent, now: now + 35 * 60_000, calendar: cal).pool, 7 * 60_000)
// Breaks off: as sent
sent.breaks.minutes = 0
eq(Breaks.pool(sent, now: now + 70 * 60_000, calendar: cal).pool, 2 * 60_000)

// --- Challenges ---
eq(Challenge.decode("RANDOM:200"), Challenge(type: .random, amount: 200))
eq(Challenge.decode("JUNK"), nil)
check(Challenge.matches(" I am  choosing ", "i am choosing"), "phrase")
check(Challenge.matches("abcde fghjk", "abcdefghjk", ignoreSpaces: true), "random")
check(!Challenge.matches("", ""), "empty")
eq(Challenge.randomText(12).replacingOccurrences(of: " ", with: "").count, 12)

// --- The shared list ---
var items = BlockItems.set([:], kind: .site, name: "reddit.com", phone: true, mac: true, now: 10)
let phoneCopy = BlockItems.set(items, kind: .site, name: "reddit.com", phone: nil, mac: false, now: 20)
let macCopy = BlockItems.set(items, kind: .site, name: "reddit.com", phone: false, mac: nil, now: 15)
let merged = BlockItems.mergeAll(phoneCopy, macCopy)
check(merged["s_reddit,com"].map { !$0.phone && !$0.mac } ?? false, "later change wins")
items = BlockItems.set([:], kind: .app, name: "Discord", phone: true, mac: nil, now: 5, pkg: "com.discord")
let macItems = BlockItems.set([:], kind: .app, name: "discord", phone: nil, mac: true, now: 6, bundle: "com.hnc.Discord")
let both = BlockItems.mergeAll(items, macItems)
eq(both.count, 1)
eq(BlockItems.macApps(both), ["com.hnc.Discord"])
eq(BlockItem.id(.app, "!!"), "a_x" + String(BlockItem.javaHash("!!"), radix: 16))
let roundTrip = BlockItems.decode(BlockItems.encode(both))
eq(roundTrip, both)
// The same app under a release channel's name is one item, as on the phone
eq(BlockItem.id(.app, "T3 Code (Beta)"), "a_t3code")
eq(BlockItem.id(.app, "Chrome Beta"), "a_chrome")
eq(BlockItem.key("BetaSeries"), "betaseries")
eq(BlockItem.key("(X)"), "x")
let twoCopies: [String: Any] = [
    "a_t3code": ["k": "app", "n": "T3 Code", "p": "com.t3tools.t3code", "ph": true, "tph": 300] as [String: Any],
    "a_t3codebeta": ["k": "app", "n": "T3 Code (Beta)", "m": "com.t3tools.t3code", "ph": true, "tph": 100, "mc": true, "tmc": 200] as [String: Any],
]
let oneCopy = BlockItems.decode(twoCopies)
eq(oneCopy.count, 1)
check(oneCopy["a_t3code"].map { $0.name == "T3 Code" && $0.phone && $0.mac && $0.phoneAt == 300 && $0.bundle == "com.t3tools.t3code" } ?? false, "copies become one")
eq(BlockItems.macApps(oneCopy), ["com.t3tools.t3code"])
// Each device blocks what's switched on for it
let matchedItems = BlockItems.matched(BlockItems.set([:], kind: .site, name: "x.com", phone: true, mac: false, now: 1))
eq(BlockItems.macSites(matchedItems), [])
check(matchedItems["s_x,com"]?.blocked ?? false, "blocked on the phone")
// Blocking or unblocking everywhere sets every switch
var tvItem = BlockItem(kind: .app, name: "YouTube", pkg: "com.google.youtube")
tvItem.tv = true; tvItem.tvAt = 5; tvItem.phone = true; tvItem.phoneAt = 5
let unblocked = BlockItems.block([tvItem.id: tvItem], kind: .app, name: "YouTube", on: false, now: 9)
check(unblocked[tvItem.id].map { !$0.phone && !$0.mac && !$0.tv && !$0.blocked && $0.phoneAt == 9 && $0.tvAt == 9 } ?? false, "unblock everywhere")
let reblocked = BlockItems.block(unblocked, kind: .app, name: "YouTube", on: true, now: 12, bundle: "com.google.yt")
check(reblocked[tvItem.id].map { $0.phone && $0.mac && $0.tv && $0.blocked && $0.bundle == "com.google.yt" } ?? false, "block everywhere")
eq(BlockItems.decode(BlockItems.encode(reblocked)), reblocked)
// One device on its own
let tvOff = BlockItems.set(reblocked, kind: .app, name: "YouTube", phone: nil, mac: nil, now: 20, tv: false)
check(tvOff[tvItem.id].map { $0.phone && $0.mac && !$0.tv && $0.tvAt == 20 && $0.blocked } ?? false, "one device")
var withTv = tvOff[tvItem.id]!; withTv.tvName = "YouTube"; withTv.tv = true
eq(BlockItems.matched([withTv.id: withTv])[withTv.id]?.tv, true)
withTv.tvName = nil
eq(BlockItems.matched([withTv.id: withTv])[withTv.id]?.tv, false)

// --- Hardcore (phone: HardcoreTest): off, blocked or hardcore on each device ---
func reddit(_ state: BlockItems.State, _ device: BlockDevice = .phone, now: Ms = 10, from: [String: BlockItem] = [:]) -> [String: BlockItem] {
    BlockItems.setState(from, kind: .site, name: "reddit.com", device: device, state: state, now: now)
}
var hardItems = reddit(.on, .mac, from: reddit(.hard, .phone))
eq(BlockItems.state(hardItems.values.first, .phone), .hard)
eq(BlockItems.state(hardItems.values.first, .mac), .on)
eq(BlockItems.state(hardItems.values.first, .tv), .off)
eq(BlockItems.macHardSites(BlockItems.matched(hardItems)), [])
hardItems = reddit(.hard, .mac, now: 11, from: hardItems)
eq(BlockItems.macHardSites(BlockItems.matched(hardItems)), ["reddit.com"])
eq(BlockItems.macSites(BlockItems.matched(hardItems)), ["reddit.com"])
eq(hardItems.values.first?.macAt, 11)
// Turning a device off takes hardcore with it, by either way of switching
let hardOff = reddit(.off, from: reddit(.hard)).values.first!
check(!hardOff.phone && !hardOff.phoneHard && !hardOff.hard(.phone), "off clears hardcore")
eq(BlockItems.state(reddit(.on, from: [hardOff.id: hardOff]).values.first, .phone), .on)
check(!(BlockItems.set(reddit(.hard), kind: .site, name: "reddit.com", phone: false, mac: nil, now: 20).values.first!.phoneHard), "set off clears hardcore")
var tvHardItem = BlockItems.setState([:], kind: .app, name: "YouTube", device: .tv, state: .hard, now: 5, tvName: "YouTube")
check(!(BlockItems.block(tvHardItem, kind: .app, name: "YouTube", on: false, now: 6).values.first!.tvHard), "block off clears tv hardcore")
// Hardcore only counts while its switch is on
var stray = BlockItem(kind: .site, name: "x.com"); stray.macHard = true
check(!stray.hard(.mac), "hardcore needs the switch")
eq(BlockItems.macHardSites(BlockItems.matched([stray.id: stray])), [])
// Hardcore travels with its switch when copies meet
let hardStart = reddit(.on)
let madeHard = reddit(.hard, now: 20, from: hardStart)
let turnedOff = reddit(.off, now: 15, from: hardStart)
eq(BlockItems.state(BlockItems.mergeAll(madeHard, turnedOff).values.first, .phone), .hard)
eq(BlockItems.mergeAll(madeHard, turnedOff), BlockItems.mergeAll(turnedOff, madeHard))
let laterOff = reddit(.off, now: 30, from: hardStart)
eq(BlockItems.state(BlockItems.mergeAll(madeHard, laterOff).values.first, .phone), .off)
// Survives the shared list; an item from before hardcore reads as only blocked
eq(BlockItems.state(BlockItems.decode(BlockItems.encode(reddit(.hard, .mac))).values.first, .mac), .hard)
let encodedHard = BlockItems.encode(reddit(.hard, .mac)).values.first as? [String: Any]
check(encodedHard?["hmc"] as? Bool == true && encodedHard?["hph"] as? Bool == false && encodedHard?["htv"] as? Bool == false, "writes hph/hmc/htv")
eq(BlockItems.state(BlockItem(json: ["k": "site", "n": "x.com", "ph": true, "tph": 1]), .phone), .on)
// The phone's hardcore on a Mac copy that never saw it is kept when the Mac writes the list back
let fromPhone: [String: Any] = ["k": "app", "n": "Discord", "p": "com.discord", "ph": true, "tph": 3, "hph": true, "htv": true, "tv": true, "ttv": 3, "t": "Discord"]
let macWritten = BlockItems.encode(BlockItems.decode(["a_discord": fromPhone]))["a_discord"] as? [String: Any]
check(macWritten?["hph"] as? Bool == true && macWritten?["htv"] as? Bool == true, "keeps the phone's hardcore")
// Only less strict loosens
check(BlockItems.loosens(.hard, .on) && BlockItems.loosens(.on, .off) && BlockItems.loosens(.hard, .off), "looser")
check(!BlockItems.loosens(.off, .hard) && !BlockItems.loosens(.on, .hard) && !BlockItems.loosens(.off, .on), "stricter")
// Mac apps by bundle id; phone apps switched on for the Mac take their sites
var hardApps = BlockItems.setState([:], kind: .app, name: "Discord", device: .mac, state: .hard, now: 5, bundle: "com.hnc.Discord")
hardApps = BlockItems.setState(hardApps, kind: .app, name: "Steam", device: .mac, state: .on, now: 5, bundle: "com.valve.steam")
hardApps = BlockItems.setState(hardApps, kind: .app, name: "Instagram", device: .mac, state: .hard, now: 5, pkg: "com.instagram.android")
hardApps = BlockItems.setState(hardApps, kind: .app, name: "Reddit", device: .mac, state: .on, now: 5, pkg: "com.reddit.frontpage")
eq(BlockItems.macHardApps(BlockItems.matched(hardApps)), ["com.hnc.Discord"])
eq(BlockItems.macApps(BlockItems.matched(hardApps)), ["com.hnc.Discord", "com.valve.steam"])
eq(BlockItems.macAppSites(hardApps, hard: true), ["instagram.com"])
eq(BlockItems.macAppSites(hardApps), ["instagram.com", "reddit.com", "redd.it"])
tvHardItem = BlockItems.setState([:], kind: .app, name: "Steam", device: .tv, state: .hard, now: 5)
check(!(BlockItems.matched(tvHardItem).values.first!.tvHard), "hardcore needs the device to have the app")

// --- Wait unlock ---
eq(Wait.state(requestedAt: 0, waitMinutes: 15, now: now), .none)
eq(Wait.state(requestedAt: now - 60_000, waitMinutes: 15, now: now), .waiting(left: 14 * 60_000))
eq(Wait.state(requestedAt: now - 15 * 60_000, waitMinutes: 15, now: now), .ready(left: 10 * 60_000))
eq(Wait.state(requestedAt: now - 25 * 60_000, waitMinutes: 15, now: now), .none)

// --- Locked until: the latest running timer on any device ---
p = phone
eq(Lockdown.lockedUntil(p, now: now), nil)
p.timedUntil = now + hour
eq(Lockdown.lockedUntil(p, now: now), now + hour)
p.timedUntil = now - 1; p.phoneTimedUntil = now - 1; p.tvTimedUntil = now
eq(Lockdown.lockedUntil(p, now: now), nil)
p.timedUntil = now + hour; p.phoneTimedUntil = now + 3 * hour; p.tvTimedUntil = now + 2 * hour
eq(Lockdown.lockedUntil(p, now: now), now + 3 * hour)
// The Mac's own timed start counts before the phone has done it, on the phone too
let started = Lockdown.effective(phone: phone, pending: [Command(type: .start, devices: Devices.both, until: now + hour, at: now)], now: now)
eq(Lockdown.lockedUntil(started, now: now), now + hour)
eq(started.phoneTimedUntil, now + hour)
eq(Lockdown.lockedUntil(Lockdown.effective(phone: phone, pending: [Command(type: .start, until: 0, at: now)], now: now), now: now), nil)

// --- Reading the phone's state and the stream ---
let json: [String: Any] = ["v": 2, "mac": ["manual": true, "timedUntil": 1_763_000_000_000 as Int64, "windows": [[1, 2], [5, 3]], "breakUntil": 7],
                           "phone": ["on": true, "until": 9, "timedUntil": 11], "tv": ["timedUntil": 12], "sites": ["0": "reddit.com", "1": "x.com"], "challenge": "WAIT:30",
                           "applied": ["a"], "breaks": "{\"minutes\":2}", "breakPool": 900_000, "breakPoolNext": 13]
let read = PhoneState(json: json)!
check(read.manual && read.timedUntil == 1_763_000_000_000 && read.breakUntil == 7 && read.phoneOn && read.phoneUntil == 9, "fields")
eq(read.windows, [Window(start: 1, end: 2)])
check(read.phoneTimedUntil == 11 && read.tvTimedUntil == 12, "timers")
check(PhoneState(json: ["mac": [:], "phone": ["on": true]])!.phoneTimedUntil == 0, "no phone timer")
eq(read.sites, ["reddit.com", "x.com"])
eq(read.challenge, Challenge(type: .wait, amount: 30))
eq(read.applied ?? [], ["a"])
eq(read.breaks.minutes, 2)
check(read.breakPool == 900_000 && read.breakPoolNext == 13, "break pool")
// A phone from before
let before = PhoneState(json: ["manualOn": false, "timedUntil": 5 as Int64, "unlock": "password", "schedules": ""])!
check(before.timedUntil == 5 && before.challenge == Challenge(type: .password) && before.applied == nil, "old phone")
var tree = EventTree()
tree.apply("put", at: "/", ["mac": ["manual": false], "sites": ["a.com"], "v": 2])
tree.apply("put", at: "/mac/manual", true)
tree.apply("patch", at: "/", ["challenge": "TAPS:20"])
tree.apply("put", at: "/sites/1", "b.com")
let streamed = PhoneState(json: tree.value)!
check(streamed.manual && streamed.challenge == Challenge(type: .taps, amount: 20), "stream updates")
eq(streamed.sites, ["a.com", "b.com"])
tree.apply("put", at: "/", NSNull())
check(tree.value == nil, "deleted")
// The shared list as streamed: a write of "id/field" arrives as a patch at "/" with those paths as keys
var itemsTree = EventTree()
itemsTree.apply("put", at: "/", ["a_t3codebeta": ["k": "app", "n": "T3 Code (Beta)", "m": "com.t3tools.t3code", "mc": true, "tmc": 1 as Int64]])
itemsTree.apply("patch", at: "/", ["a_t3codebeta/mc": false, "a_t3codebeta/tmc": 5 as Int64])
var streamedItems = BlockItems.decode(itemsTree.value)
check(streamedItems["a_t3code"]?.mac == false && streamedItems["a_t3code"]?.macAt == 5, "deep patch changes the field")
check((itemsTree.value as? [String: Any])?["a_t3codebeta/mc"] == nil, "no key named by the path")
itemsTree.apply("patch", at: "/", ["a_t3code/k": "app", "a_t3code/n": "T3 Code", "a_t3code/p": "com.t3tools.t3code", "a_t3codebeta": NSNull()])
streamedItems = BlockItems.decode(itemsTree.value)
check(streamedItems.count == 1 && streamedItems["a_t3code"]?.name == "T3 Code", "old key deleted in a patch")
itemsTree.apply("patch", at: "/a_t3code", ["mc": true, "tmc": 9 as Int64])
check(BlockItems.decode(itemsTree.value)["a_t3code"]?.mac == true, "patch at a path")

// --- Settings changed from the Mac (phone: RemoteSettingsTest, BreaksTest, ChallengeTest, LockdownTest) ---
let ruled = PhoneState(json: ["mac": [:], "passwordHash": "", "phrase": "stay on task",
                              "rules": ["schedules": "31:1320:420;96:1410:480", "triggers": "TOTAL:300:420:7;JUNK", "passwordSet": true]])!
check(ruled.rulesKnown && ruled.passwordSet, "rules read")
eq(ruled.schedules.map(\.encoded), ["31:1320:420", "96:1410:480"])
eq(ruled.triggers, [Trigger(minutes: 300, until: 420)])
check(!PhoneState(json: ["mac": [:]])!.rulesKnown, "phone from before sends no rules")
eq(LockdownSettings.value(LockdownSettings.schedules, in: ruled), "31:1320:420;96:1410:480")
eq(LockdownSettings.value(LockdownSettings.triggers, in: ruled), "TOTAL:300:420:7")
// Schedules: taking one off, or covering less, loosens; adding doesn't
let weeknights = Schedule(days: Schedule.weekdays, start: 1320, end: 420)
check(Schedule.coverageLost([weeknights], []), "removed")
check(Schedule.coverageLost([weeknights], [Schedule(days: Schedule.weekdays, start: 1380, end: 420)]), "later start")
check(!Schedule.coverageLost([weeknights], [weeknights, Schedule(days: Schedule.weekends, start: 0, end: 0)]), "added")
check(!Schedule.coverageLost([weeknights], [Schedule(days: Schedule.everyDay, start: 1320, end: 420)]), "more days")
check(!Schedule.coverageLost([], [weeknights]), "none before")
check(weeknights.covers(day: 1, minute: 60) && weeknights.covers(day: 5, minute: 60) && !weeknights.covers(day: 6, minute: 60) && weeknights.covers(day: 4, minute: 1400), "overnight")
check(LockdownSettings.loosens(LockdownSettings.schedules, to: "", from: ruled), "all schedules off")
check(!LockdownSettings.loosens(LockdownSettings.schedules, to: "31:1320:420;96:1410:480;127:0:0", from: ruled), "schedule added")
// Lock after: more time first, another end, or taken off loosens
check(LockdownSettings.loosens(LockdownSettings.triggers, to: "", from: ruled), "trigger off")
check(LockdownSettings.loosens(LockdownSettings.triggers, to: "TOTAL:360:420:7", from: ruled), "more time")
check(LockdownSettings.loosens(LockdownSettings.triggers, to: "TOTAL:300:360:7", from: ruled), "other end")
check(!LockdownSettings.loosens(LockdownSettings.triggers, to: "TOTAL:240:420:7", from: ruled), "less time")
check(!LockdownSettings.loosens(LockdownSettings.triggers, to: "TOTAL:300:420:7;TOTAL:600:60:7", from: ruled), "trigger added")
// Challenges, as on the phone
check(Challenge.loosens(Challenge(type: .random, amount: 200), Challenge(type: .random, amount: 80)), "fewer characters")
check(!Challenge.loosens(Challenge(type: .random, amount: 80), Challenge(type: .random, amount: 200)), "more characters")
check(Challenge.loosens(Challenge(type: .password), Challenge(type: .hold, amount: 30)), "leaving the password")
check(!Challenge.loosens(Challenge(type: .password), Challenge(type: .never)), "never is stricter than the password")
check(Challenge.loosens(Challenge(type: .never), Challenge(type: .password)), "leaving never")
check(!Challenge.loosens(Challenge(type: .hold, amount: 30), Challenge(type: .wait, amount: 15)), "wait is harder")
eq(Challenge(type: .random, amount: 200).difficulty(), 3)
eq(Challenge(type: .never).difficulty(), 6)
check(LockdownSettings.loosens(LockdownSettings.phrase, to: "short", from: ruled), "shorter phrase")
check(!LockdownSettings.loosens(LockdownSettings.phrase, to: "stay on task, really", from: ruled), "longer phrase")
// Breaks, as on the phone (BreaksTest)
var strict = BreakConfig(); strict.minutes = 5; strict.every = 60; strict.cap = 30; strict.reset = true
var more = strict; more.minutes = 10
check(strict.loosens(to: more), "more earned")
var capped = strict; capped.cap = 0
check(strict.loosens(to: capped), "cap taken off")
var fewer = strict; fewer.minutes = 2
check(!strict.loosens(to: fewer), "less earned")
var offAdded = strict; offAdded.off = [weeknights]
check(!strict.loosens(to: offAdded) && offAdded.loosens(to: strict), "times off")
var auto = strict; auto.autoMinutes = 5; auto.autoEvery = 50
check(strict.loosens(to: auto), "automatic breaks on")
// Written as the phone writes it, and read back the same
var written = strict; written.off = [weeknights]; written.challenge = Challenge(type: .hold, amount: 30)
let reread = BreakConfig.decode(written.encoded)
check(reread.minutes == 5 && reread.cap == 30 && reread.reset && reread.off.map(\.encoded) == ["31:1320:420"] && reread.challenge == written.challenge, "breaks written")
// A change made here shows straight away, until the phone has it
let setCommand = Command(type: .set, devices: Devices.both, at: now, key: LockdownSettings.challenge, value: "TAPS:300")
eq(Lockdown.effective(phone: ruled, pending: [setCommand], now: now).challenge, Challenge(type: .taps, amount: 300))
var took = ruled; took.applied = [setCommand.id]
eq(Lockdown.effective(phone: took, pending: [setCommand], now: now).challenge, ruled.challenge)
eq(Lockdown.effective(phone: ruled, pending: [Command(type: .set, at: now - 25 * hour, key: LockdownSettings.phrase, value: "old one")], now: now).phrase, "stay on task")
let coded = try! JSONDecoder().decode(Command.self, from: JSONEncoder().encode(setCommand))
check(coded.key == LockdownSettings.challenge && coded.value == "TAPS:300", "set kept")
check(setCommand.json["key"] as? String == "challenge" && setCommand.json["value"] as? String == "TAPS:300", "set sent")

check(Firebase.validKey("abcdefghijkmnpqrstuvwxyz23456789abcdefgh"), "key")
check(!Firebase.validKey("short"), "short key")
check(Firebase.validURL("https://jl-default-rtdb.europe-west1.firebasedatabase.app"), "url")
check(!Firebase.validURL("http://example.com"), "bad url")

// --- Heartbeat (phone: MacHeartbeatTest) ---
let beat0: Ms = 1_800_000_000_000
var beats = Heartbeat.add([], at: beat0)
eq(beats, [[beat0, beat0]])
beats = Heartbeat.add(beats, at: beat0 + 180_000)
eq(beats, [[beat0, beat0 + 180_000]])
// Over 10 minutes later: a gap, so a new span
beats = Heartbeat.add(beats, at: beat0 + 180_000 + 11 * 60_000)
eq(beats.count, 2)
eq(beats[1], [beat0 + 840_000, beat0 + 840_000])
// Ones ended over a week ago go
eq(Heartbeat.add(beats, at: beat0 + 8 * 24 * 3_600_000), [[beat0 + 8 * 24 * 3_600_000, beat0 + 8 * 24 * 3_600_000]])
// The clock going back starts again
eq(Heartbeat.add(beats, at: beat0 - 60_000), [[beat0 - 60_000, beat0 - 60_000]])
eq(Heartbeat.decode([[NSNumber(value: 1), NSNumber(value: 2)], [NSNumber(value: 5)], "x", [NSNumber(value: 9), NSNumber(value: 4)]] as [Any]), [[1, 2]])
eq(Heartbeat.decode(nil), [])

// --- Pairing link (phone: PairingLinkTest) ---
let sampleKey = "abcdefghijkmnpqrstuvwxyz23456789abcdefgh"
let sampleURL = "https://example-default-rtdb.europe-west1.firebasedatabase.app"
let sampleLink = PairingLink.make(url: sampleURL, key: sampleKey)
eq(sampleLink, "jlauncher://pair?url=https%3A%2F%2Fexample-default-rtdb.europe-west1.firebasedatabase.app&key=" + sampleKey)
eq(PairingLink.read(sampleLink)?.url, sampleURL)
eq(PairingLink.read(sampleLink)?.key, sampleKey)
let oddURL = "https://x.firebaseio.com/a b?c=1&d=2"
eq(PairingLink.make(url: oddURL, key: "k"), "jlauncher://pair?url=https%3A%2F%2Fx.firebaseio.com%2Fa+b%3Fc%3D1%26d%3D2&key=k")
eq(PairingLink.read(PairingLink.make(url: oddURL, key: "k"))?.url, oddURL)
eq(PairingLink.read("  \n" + sampleLink + " \n")?.key, sampleKey)
eq(PairingLink.read("jlauncher://pair?key=" + sampleKey + "&url=https%3A%2F%2Fa.firebaseio.com")?.url, "https://a.firebaseio.com")
check(PairingLink.read(sampleURL) == nil, "a plain server isn't a link")
check(PairingLink.read(sampleKey) == nil, "a plain key isn't a link")
check(PairingLink.read("jlauncher://pair?url=https%3A%2F%2Fa.firebaseio.com") == nil, "no key")
check(PairingLink.read("jlauncher://pair?key=abc") == nil, "no server")
check(PairingLink.read("jlauncher://pair?url=&key=abc") == nil, "empty server")
check(PairingLink.read("jlauncher://other?url=a&key=b") == nil, "other link")
check(PairingLink.read("") == nil, "empty")

// The scanner's decoding, on a generated QR code of a link (needs Vision: on the Mac only)
#if canImport(Vision)
if let image = QRCodes.make(sampleLink) {
    let read = QRCodes.read(image)
    eq(read, [sampleLink])
    eq(read.first.flatMap(PairingLink.read)?.key, sampleKey)
} else { check(false, "QR code made") }
#endif

// --- Journal (phone: JournalTextTest, JournalSyncTest) ---
eq(JournalText.preview("One line.\n\nTwo lines."), "One line. Two lines.")
do {
    let preview = JournalText.preview(String(repeating: "word ", count: 100).trimmingCharacters(in: .whitespaces), max: 50)
    check(preview.hasSuffix("word…") && preview.count <= 51, "cut at a word: \(preview)")
}
eq(JournalText.words("  Beach  DOG "), ["beach", "dog"])
check(JournalText.matches("Took the dog to the beach", ["beach", "dog"]), "every word")
check(!JournalText.matches("Took the dog out", ["beach", "dog"]), "not every word")
do {
    let snippet = JournalText.snippet(String(repeating: "a ", count: 200) + "the beach was cold " + String(repeating: "b ", count: 200), ["beach"], radius: 20)
    check(snippet.hasPrefix("…") && snippet.hasSuffix("…") && snippet.contains("beach") && snippet.count < 60, "around the match: \(snippet)")
    let near = JournalText.snippet(String(repeating: "x ", count: 100) + "dog and beach" + String(repeating: " y", count: 100), ["beach", "dog"], radius: 20)
    eq(near.components(separatedBy: "dog and beach").count - 1, 1)
    eq(near.filter { $0 == "…" }.count, 2)
    let far = JournalText.snippet("dog " + String(repeating: "z ", count: 300) + "beach", ["dog", "beach"], radius: 10)
    check(far.hasPrefix("dog") && far.hasSuffix("beach") && far.contains("…"), "far apart: \(far)")
}
eq(JournalText.snippet("Hello there.", ["nope"]), "Hello there.")
eq(JournalText.matchRanges("Dog and dog cat", ["cat", "dog"]), [NSRange(location: 0, length: 3), NSRange(location: 8, length: 3), NSRange(location: 12, length: 3)])
eq(JournalText.wordCount("It's a fine day, 2 dogs."), 6)
eq(JournalText.wordCount(""), 0)
do {
    let notes = Journal.decode([
        "2026-12-01": ["t": "Walked", "m": 1, "s": "A walk", "e": "x1"],
        "2026-12-02": ["t": "  "],
        "nope": ["t": "x"],
        "2026-12-03": ["t": "Wrote", "m": 9],
    ] as [String: Any])
    eq(Set(notes.keys), ["2026-12-01", "2026-12-03"])
    eq(notes["2026-12-01"], JournalNote(date: "2026-12-01", text: "Walked", mood: 1, summary: "A walk", edit: "x1"))
    eq(notes["2026-12-03"]?.mood, 4)
    check(Journal.decode(nil).isEmpty, "nothing")
    let edit = JournalEdit(id: "x2", date: "2026-12-01", text: "Walked far", base: "Walked", at: 5)
    check(!Journal.settled(edit, by: notes["2026-12-01"]), "not taken yet")
    check(Journal.settled(edit, by: JournalNote(date: "2026-12-01", text: "Walked\n\nWalked far", edit: "x2")), "taken, kept beside")
    check(Journal.settled(edit, by: JournalNote(date: "2026-12-01", text: "Walked far ")), "reads the same")
    let shown = Journal.shown(notes, edits: ["2026-12-01": edit, "2026-12-03": JournalEdit(date: "2026-12-03", text: " ", base: "Wrote", at: 6),
                                             "2026-12-04": JournalEdit(date: "2026-12-04", text: "New", base: "", at: 7)])
    eq(shown["2026-12-01"]?.text, "Walked far")
    eq(shown["2026-12-01"]?.mood, 1)
    eq(shown["2026-12-01"]?.summary, nil)
    check(shown["2026-12-03"] == nil, "cleared here")
    eq(shown["2026-12-04"]?.text, "New")
    eq(Journal.clean(" Went out.  Then\thome. \r\n\n\n\nNext "), "Went out. Then home.\n\nNext")
    check(Journal.settled(JournalEdit(id: "x3", date: "2026-12-01", text: "Walked  far", base: "", at: 8), by: JournalNote(date: "2026-12-01", text: "Walked far")), "tidied by the phone")
    eq(Journal.key(Journal.day("2026-03-29")!), "2026-03-29")
    check(Journal.day("2026-3-29") == nil, "not a date")
    let json = edit.json
    eq(json["t"] as? String, "Walked far")
    eq(json["b"] as? String, "Walked")
}

// --- Stats on the Mac (phone: StatsSyncTest) ---
do {
    let defsJSON: [String: Any] = [
        "stats": [
            ["id": "mood", "name": "Mood", "color": "#FFC107", "grid": "..X..\n.X.X.", "faces": [4, 3, 2, 1, 0], "labels": [], "daily": true, "invert": false, "medicine": false, "q": ""],
            ["id": "s1", "name": "Energy", "color": "#1565C0", "grid": "X", "faces": [0, 2, 4], "labels": ["High", "", "Low"], "daily": true, "invert": true, "medicine": false, "q": "Energy?"],
            ["id": "s2", "name": "Coffee", "color": "#6D4C41", "grid": "X", "faces": [4, 0], "labels": [], "daily": false, "invert": false, "medicine": true, "q": ""],
            ["name": "no id"],
        ],
        "check": ["on": true, "at": 1260, "catchUp": true, "catchUpUntil": 720, "today": "2026-12-04", "zone": "Australia/Sydney", "supNames": ["Same", "Changed"]],
    ]
    let defs = StatDefs.decode(defsJSON)!
    eq(defs.stats.map(\.id), ["mood", "s1", "s2"])
    eq(defs.daily.map(\.id), ["mood", "s1"])
    eq(defs.stats[0].grid, ["..X..", ".X.X."])
    eq(defs.stats[1].faces, [0, 2, 4])
    eq(defs.stats[1].labels, ["High", "", "Low"])
    check(defs.stats[1].invert && defs.stats[2].medicine, "flags")
    eq(defs.check.at, 1260)
    eq(defs.check.zone, "Australia/Sydney")
    check(StatDefs.decode(["nothing": 1]) == nil, "not defs")
    let rgb = defs.stats[1].rgb
    check(abs(rgb.0 - 0x15 / 255.0) < 0.001 && abs(rgb.2 - 0xC0 / 255.0) < 0.001, "colour")

    let days = Stats.decodeDays([
        "2026-12-03": ["m": 1, "v": ["s1": 2, "bad": 9], "c": true, "at": 5],
        "2026-12-04": ["m": -1, "v": [:], "c": false, "sq": true],
        "nope": ["m": 1],
    ])
    eq(days.keys.sorted(), ["2026-12-03", "2026-12-04"])
    eq(days["2026-12-03"]?.mood, 1)
    eq(days["2026-12-03"]?.values, ["s1": 2])
    check(days["2026-12-03"]?.done == true, "done")
    eq(days["2026-12-04"]?.mood, nil)
    check(days["2026-12-04"]?.supAsked == true && days["2026-12-04"]?.supChanged == nil, "supplements asked")

    // Faces set here show over the phone's until it has them
    let edit = StatEdit(date: "2026-12-04", stat: "s1", face: 0, at: 10)
    let clear = StatEdit(date: "2026-12-03", stat: "mood", face: -1, at: 11)
    let shown = Stats.shown(days, edits: [edit, clear], checks: [])
    eq(shown["2026-12-04"]?.values["s1"], 0)
    eq(shown["2026-12-03"]?.mood, nil)
    check(!Stats.settled(edit, by: days["2026-12-04"]), "not taken yet")
    var taken = days["2026-12-04"]!; taken.values["s1"] = 0
    check(Stats.settled(edit, by: taken), "taken")
    check(Stats.settled(clear, by: StatDay(date: "2026-12-03")), "cleared")
    eq(edit.json["face"] as? Int, 0)

    // The check: steps, result, due
    let steps = Stats.steps(defs, day: days["2026-12-04"])
    eq(steps.map(\.id), ["mood", "s1", "supplements"])
    eq(steps.last?.labels, ["Same", "Changed"])
    eq(Stats.steps(defs, day: days["2026-12-03"]).map(\.id), ["mood", "s1"])
    check(Stats.result(steps, answers: ["mood": 1, "s1": 2], date: "2026-12-04", note: "", at: 1) == nil, "needs every step")
    let done = Stats.result(steps, answers: ["mood": 1, "s1": 2, "supplements": 0], date: "2026-12-04", note: "Walked", at: 1)!
    eq(done.mood, 1)
    eq(done.values, ["s1": 2])
    eq(done.supChanged, true)
    eq(done.json["sc"] as? Bool, true)
    eq(done.json["note"] as? String, "Walked")
    eq(Stats.result(steps, answers: ["mood": 1, "s1": 2, "supplements": 4], date: "d", note: "", at: 1)?.supChanged, false)
    let afterCheck = Stats.shown(days, edits: [], checks: [done])["2026-12-04"]!
    check(afterCheck.done && afterCheck.mood == 1, "a check done here shows as done")
    check(!Stats.settled(done, by: days["2026-12-04"]), "phone hasn't it")
    check(Stats.settled(done, by: afterCheck), "phone has it")

    var rules = defs.check
    rules.zone = "UTC"
    func utc(_ s: String) -> Date {
        let f = DateFormatter(); f.timeZone = TimeZone(identifier: "UTC"); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH:mm"
        return f.date(from: s)!
    }
    var doneDays: Set<String> = ["2026-12-03"]
    eq(Stats.checkDue(rules, done: { doneDays.contains($0) }, now: utc("2026-12-04 20:59")), String?.none)
    eq(Stats.checkDue(rules, done: { doneDays.contains($0) }, now: utc("2026-12-04 21:00")), "2026-12-04")
    // Yesterday missed: asked until the catch-up time
    doneDays = []
    eq(Stats.checkDue(rules, done: { doneDays.contains($0) }, now: utc("2026-12-04 11:59")), "2026-12-03")
    eq(Stats.checkDue(rules, done: { doneDays.contains($0) }, now: utc("2026-12-04 12:00")), nil)
    eq(Stats.checkDue(rules, done: { doneDays.contains($0) }, now: utc("2026-12-04 22:00")), "2026-12-04")
    eq(Stats.checkDue(rules, done: { _ in false }, now: utc("2026-12-04 22:00"), snoozedUntil: utc("2026-12-04 22:30")), nil)
    rules.catchUp = false
    eq(Stats.checkDue(rules, done: { _ in false }, now: utc("2026-12-04 08:00")), nil)
    rules.on = false
    eq(Stats.checkDue(rules, done: { _ in false }, now: utc("2026-12-04 22:00")), nil)
    // The phone's date, not the Mac's: 23:30 UTC is already the 5th in Sydney
    rules.on = true; rules.zone = "Australia/Sydney"
    eq(Stats.checkDue(rules, done: { $0 == "2026-12-04" }, now: utc("2026-12-04 23:30")), String?.none)
    eq(Stats.key(utc("2026-12-04 23:30"), Stats.calendar(rules)), "2026-12-05")

    eq(Stats.add("2026-12-31", days: 1), "2027-01-01")
    eq(Stats.add("2026-03-01", days: -1), "2026-02-28")
    eq(Stats.dayList(days, today: "2026-12-05"), ["2026-12-03", "2026-12-04", "2026-12-05"])
    eq(Stats.dayList([:], today: "2026-12-05"), ["2026-12-05"])
}

// --- Journal: adding to today on the Mac ---
eq(Journal.appended("Walked", " Read a book "), "Walked\n\nRead a book")
eq(Journal.appended("", "First"), "First")
eq(Journal.appended("Walked", "  "), String?.none)

// --- Apps and websites: what was made stricter here (phone: LockdownPageFragment.setState) ---
do {
    var fresh = FreshBlocks(lockdownOn: false)
    let key = FreshBlocks.key("s_reddit,com", "Mac")
    check(!fresh.free(key, to: .off), "not blocked here")
    fresh.changed(key, from: .off, to: .on)
    check(fresh.free(key, to: .off), "blocked here: free to undo")
    check(fresh.free(key, to: .hard), "stricter is always free")
    fresh.changed(key, from: .on, to: .hard)
    check(fresh.free(key, to: .on), "made hardcore here")
    fresh.changed(key, from: .hard, to: .on)
    check(!fresh.free(key, to: .on) && fresh.free(key, to: .off), "back to blocked")
    // Lockdown turning on ends it: blocked before it, not free once it's on
    fresh.lockdown(on: false)
    check(fresh.free(key, to: .off), "still off")
    fresh.lockdown(on: true)
    check(!fresh.free(key, to: .off), "lockdown turned on")
    fresh.changed(key, from: .off, to: .on)
    fresh.lockdown(on: true)
    check(fresh.free(key, to: .off), "blocked during lockdown: free to undo")
    var started = FreshBlocks(lockdownOn: true)
    started.changed("a", from: .off, to: .on)
    started.lockdown(on: true)
    check(started.free("a", to: .off), "opened during lockdown")

    check(!LoosenRule.needsGate(old: .off, new: .on, freeHere: false), "stricter")
    check(LoosenRule.needsGate(old: .on, new: .off, freeHere: false), "looser")
    check(!LoosenRule.needsGate(old: .on, new: .off, freeHere: true), "made here")
    eq(LoosenRule.decide(lockdownOn: false, now: 10, graceUntil: 0, lockedUntil: 99, challengeNothing: false), .free)
    eq(LoosenRule.decide(lockdownOn: true, now: 10, graceUntil: 20, lockedUntil: 99, challengeNothing: false), .locked(until: 99))
    eq(LoosenRule.decide(lockdownOn: true, now: 10, graceUntil: 20, lockedUntil: nil, challengeNothing: false), .free)
    eq(LoosenRule.decide(lockdownOn: true, now: 10, graceUntil: 20, lockedUntil: nil, challengeNothing: false, never: true), .unlock)
    eq(LoosenRule.decide(lockdownOn: true, now: 30, graceUntil: 20, lockedUntil: 99, challengeNothing: false), .locked(until: 99))
    eq(LoosenRule.decide(lockdownOn: true, now: 30, graceUntil: 20, lockedUntil: nil, challengeNothing: false), .unlock)
    eq(LoosenRule.decide(lockdownOn: true, now: 30, graceUntil: 20, lockedUntil: nil, challengeNothing: true), .free)
}

// --- Stopped during lockdown (phone: MacWatchTest) ---
do {
    eq(Heartbeat.interval(locked: true), 60)
    eq(Heartbeat.interval(locked: false), Heartbeat.every)
    check(RunNote.report(left: nil, now: 100) == nil, "quit properly")
    check(RunNote.report(left: RunNote(lastBeat: 50, locked: false), now: 100) == nil, "not in lockdown")
    let r = RunNote.report(left: RunNote(lastBeat: 50, locked: true), now: 100, id: "x")!
    eq(r["type"] as? String, "unclean")
    eq(r["since"] as? Ms, 50)
    eq(r["at"] as? Ms, 100)
    eq(r["id"] as? String, "x")
    let data = try! JSONEncoder().encode(RunNote(lastBeat: 7, locked: true))
    eq(try? JSONDecoder().decode(RunNote.self, from: data), RunNote(lastBeat: 7, locked: true))
}

// --- T3 lock ---
do {
    eq(Sites.hostPort("http://192.168.1.5:3773/inbox?x=1"), "192.168.1.5:3773")
    eq(Sites.hostPort("192.168.1.5:3773"), "192.168.1.5:3773")
    eq(Sites.hostPort("localhost:3773"), "localhost:3773")
    eq(Sites.hostPort("http://LOCALHOST:3773"), "localhost:3773")
    eq(Sites.hostPort("https://mac.tail.ts.net/"), "mac.tail.ts.net:443")
    eq(Sites.hostPort("http://[::1]:3773/x"), "[::1]:3773")
    eq(Sites.hostPort("http://user@host.lan:8080"), "host.lan:8080")
    eq(Sites.hostPort("ftp://x.com"), nil)
    eq(Sites.hostPort("a:b:c"), nil)
    eq(Sites.hostPort("x.com:99999"), nil)
    let hosts = ["192.168.1.5:3773", "100.64.0.3:3773", "localhost:3773"]
    check(Sites.blockedExact("http://192.168.1.5:3773/", by: hosts), "exact host:port")
    check(Sites.blockedExact("http://localhost:3773/thread/1", by: hosts), "localhost with port")
    check(!Sites.blockedExact("http://192.168.1.5:3000/", by: hosts), "other port")
    check(!Sites.blockedExact("http://192.168.1.5/", by: hosts), "no port")
    check(!Sites.blockedExact("http://192.168.1.50:3773/", by: hosts), "other ip")
    check(!Sites.blockedExact("http://192.168.1.5:3773/", by: []), "no hosts")
    check(!Sites.blockedExact("search words", by: hosts), "not an address")

    check(T3Lock.blockerSkips("com.t3tools.t3mod"), "Blocker skips T3 Mod")
    check(!T3Lock.blockerSkips("com.t3tools.t3code"), "official T3 Code stays blockable")
    check(!T3Lock.blockerSkips("com.hnc.Discord"), "other apps blockable")
    eq(T3Lock.lockBundle(forPkg: "com.t3tools.t3code"), "com.t3tools.t3mod")
    eq(T3Lock.lockBundle(forPkg: "com.hnc.Discord"), "com.hnc.Discord")
    eq(T3Lock.lockBundle(forPkg: nil), nil)

    let lock = Command(id: "L1", type: .lockApp, devices: Devices.both, ms: 30 * 60_000, at: 1_000_000, pkg: T3Lock.family)
    eq(lock.json["pkg"] as? String, "com.t3tools.t3code")
    eq(lock.json["type"] as? String, "lockApp")
    let decoded = try! JSONDecoder().decode(Command.self, from: JSONSerialization.data(withJSONObject: lock.json))
    eq(decoded, lock)
    let base = PhoneState(json: ["mac": [:], "updatedAt": 500 as Int64, "applied": []])!
    var eff = Lockdown.effective(phone: base, pending: [lock], now: 1_000_100)
    eq(T3Lock.appLockUntil(eff.appLocks, now: 1_000_100), 1_000_000 + 30 * 60_000)
    let lock2 = Command(id: "L2", type: .lockApp, devices: Devices.both, ms: 30 * 60_000, at: 1_100_000, pkg: T3Lock.family)
    eff = Lockdown.effective(phone: base, pending: [lock2, lock], now: 1_100_100)
    eq(T3Lock.appLockUntil(eff.appLocks, now: 1_100_100), 1_000_000 + 60 * 60_000)
    eq(eff.appLocks.filter { $0.bundle == T3Lock.macBundle }.count, 1)
    let live = PhoneState(json: ["mac": [:], "updatedAt": 500 as Int64, "applied": [],
                                 "appLocks": [["until": 5_000_000 as Int64, "bundle": "com.t3tools.t3mod"]]])!
    eff = Lockdown.effective(phone: live, pending: [lock], now: 1_000_100)
    eq(T3Lock.appLockUntil(eff.appLocks, now: 1_000_100), 5_000_000 + 30 * 60_000)
    let expiredLock = PhoneState(json: ["mac": [:], "updatedAt": 500 as Int64, "applied": [],
                                        "appLocks": [["until": 900_000 as Int64, "bundle": "com.t3tools.t3mod"]]])!
    eff = Lockdown.effective(phone: expiredLock, pending: [lock], now: 1_000_100)
    eq(T3Lock.appLockUntil(eff.appLocks, now: 1_000_100), 1_000_000 + 30 * 60_000)
    let done = PhoneState(json: ["mac": [:], "updatedAt": 2_000_000 as Int64, "applied": ["L1"],
                                 "appLocks": [["until": 2_800_000 as Int64, "bundle": "com.t3tools.t3mod"]]])!
    eff = Lockdown.effective(phone: done, pending: [lock], now: 2_000_100)
    eq(T3Lock.appLockUntil(eff.appLocks, now: 2_000_100), 2_800_000)
    eff = Lockdown.effective(phone: nil, pending: [lock], now: 1_000_100)
    eq(T3Lock.appLockUntil(eff.appLocks, now: 1_000_100), 1_000_000 + 30 * 60_000)
    let zero = Command(id: "L3", type: .lockApp, ms: 0, at: 1_000_000, pkg: T3Lock.family)
    eq(Lockdown.effective(phone: base, pending: [zero], now: 1_000_100).appLocks, [])

    let phoneT3 = PhoneState(json: ["mac": [:], "lockMinutes": 45,
                                    "t3Lock": ["until": 9_000 as Int64, "byLockdown": false, "startedAt": 100 as Int64,
                                               "settings": ["browser": false, "notifications": "hold"]],
                                    "t3Settings": ["raycast": false, "notifications": "bogus", "updatedAt": 50 as Int64]])!
    eq(phoneT3.lockMinutes, 45)
    eq(phoneT3.t3Lock?.until, 9_000)
    eq(phoneT3.t3Lock?.startedAt, 100)
    eq(phoneT3.t3Lock?.settings?.browser, false)
    eq(phoneT3.t3Lock?.settings?.notifications, "hold")
    eq(phoneT3.t3Settings?.raycast, false)
    eq(phoneT3.t3Settings?.notifications, "urgent")
    eq(phoneT3.t3Settings?.updatedAt, 50)
    eq(PhoneState(json: ["mac": [:]])!.lockMinutes, 30)
    eq(PhoneState(json: ["mac": [:]])!.t3Lock, nil)
    let nullLock = PhoneState(json: ["mac": [:], "t3Lock": NSNull()])!
    eq(nullLock.t3Lock, nil)
    let defaults = T3Lock.Settings()
    eq(defaults.json["notifications"] as? String, "urgent")
    eq((defaults.json["byType"] as? [String: String])?["finished"], "hold")
    eq((defaults.json["byType"] as? [String: String])?["approvals"], "normal")
    eq(T3Lock.Settings(json: ["byType": ["approvals": "hold", "finished": "x"]])?.approvals, "hold")
    eq(T3Lock.Settings(json: ["byType": ["approvals": "hold", "finished": "x"]])?.finished, "hold")

    let modData = #"{"v":1,"webHosts":["192.168.1.5:3773","192.168.1.5:3773","http://100.64.0.3:3773/","bad host"],"settings":{"browser":false},"updatedAt":200}"#.data(using: .utf8)!
    let mod = T3Lock.ModFile(data: modData)!
    eq(mod.webHosts, ["192.168.1.5:3773", "100.64.0.3:3773"])
    eq(mod.settings?.browser, false)
    eq(mod.updatedAt, 200)
    eq(T3Lock.ModFile(data: Data("nope".utf8)), nil)
    var phoneNewer = T3Lock.Settings(); phoneNewer.raycast = false; phoneNewer.updatedAt = 300
    var phoneOlder = phoneNewer; phoneOlder.updatedAt = 100
    var phoneUndated = phoneNewer; phoneUndated.updatedAt = nil
    eq(T3Lock.currentSettings(mod: mod, phone: phoneNewer).raycast, false)
    eq(T3Lock.currentSettings(mod: mod, phone: phoneOlder).browser, false)
    eq(T3Lock.currentSettings(mod: mod, phone: phoneUndated).browser, false)
    eq(T3Lock.currentSettings(mod: nil, phone: phoneUndated).raycast, false)
    eq(T3Lock.currentSettings(mod: nil, phone: nil), T3Lock.Settings())

    func item(_ name: String, pkg: String? = nil, bundle: String? = nil, mac: Bool, hard: Bool = false) -> [String: BlockItem] {
        var it = BlockItem(kind: .app, name: name, pkg: pkg, bundle: bundle)
        it.mac = mac; it.macHard = hard
        return [it.id: it]
    }
    check(T3Lock.lockdownCovers(item("T3 Code", pkg: "com.t3tools.t3code", mac: true), blocking: true, onBreak: false), "phone T3 Code item")
    check(T3Lock.lockdownCovers(item("T3 Code (Beta)", bundle: "com.t3tools.t3code", mac: true), blocking: true, onBreak: false), "Mac T3 Code item")
    check(T3Lock.lockdownCovers(item("T3 Mod", bundle: "com.t3tools.t3mod", mac: true), blocking: true, onBreak: false), "T3 Mod item")
    check(!T3Lock.lockdownCovers(item("T3 Code", pkg: "com.t3tools.t3code", mac: false), blocking: true, onBreak: false), "both switches off")
    func phoneItem(_ name: String, pkg: String? = nil, bundle: String? = nil, hard: Bool = false) -> [String: BlockItem] {
        var it = BlockItem(kind: .app, name: name, pkg: pkg, bundle: bundle)
        it.phone = true; it.phoneHard = hard
        return [it.id: it]
    }
    check(T3Lock.lockdownCovers(phoneItem("T3 Code", pkg: "com.t3tools.t3code"), blocking: true, onBreak: false), "phone-only T3 Code item covers the Mac")
    check(T3Lock.lockdownCovers(phoneItem("T3 Mod", pkg: "com.t3tools.t3mod"), blocking: true, onBreak: false), "phone-only T3 Mod item")
    check(!T3Lock.lockdownCovers(phoneItem("T3 Code", pkg: "com.t3tools.t3code"), blocking: false, onBreak: true), "phone item lifted by a break")
    check(T3Lock.lockdownCovers(phoneItem("T3 Code", pkg: "com.t3tools.t3code", hard: true), blocking: false, onBreak: true), "phone hardcore on a break")
    check(!T3Lock.lockdownCovers(phoneItem("T3 Code", bundle: "com.t3tools.t3code"), blocking: true, onBreak: false), "phone switch on a Mac-only item")
    check(!T3Lock.lockdownCovers(phoneItem("Discord", pkg: "com.discord"), blocking: true, onBreak: false), "other phone app")
    check(!T3Lock.lockdownCovers(item("T3 Code", pkg: "com.t3tools.t3code", mac: true), blocking: false, onBreak: false), "lockdown off")
    check(!T3Lock.lockdownCovers(item("T3 Code", pkg: "com.t3tools.t3code", mac: true), blocking: false, onBreak: true), "break lifts it")
    check(T3Lock.lockdownCovers(item("T3 Code", pkg: "com.t3tools.t3code", mac: true, hard: true), blocking: false, onBreak: true), "hardcore on a break")
    check(!T3Lock.lockdownCovers(item("Discord", bundle: "com.hnc.Discord", mac: true), blocking: true, onBreak: false), "other app")

    let clock = T3Lock.Clock(wall: 1_000_000, mono: 50_000, boot: "A")
    let s0 = T3Lock.Settings()
    func unlockedAssistant(_ s: T3Lock.Settings) -> T3Lock.Settings { var s = s; s.paReplies = false; return s }
    eq(T3Lock.step(record: nil, appUntil: nil, lockdown: .none, phoneLock: nil, current: s0, clock: clock), nil)
    eq(T3Lock.step(record: nil, appUntil: 900_000, lockdown: .none, phoneLock: nil, current: s0, clock: clock), nil)
    var cur = T3Lock.Settings(); cur.browser = false
    let r1 = T3Lock.step(record: nil, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: cur, clock: clock)!
    eq(r1.appUntil, 2_800_000)
    eq(r1.monoEnd, 50_000 + 1_800_000)
    eq(r1.startedAt, 1_000_000)
    eq(r1.settings.browser, false)
    let later = T3Lock.Clock(wall: 1_060_000, mono: 110_000, boot: "A")
    let r2 = T3Lock.step(record: r1, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: s0, clock: later)!
    eq(r2.settings.browser, false)
    eq(r2.startedAt, 1_000_000)
    eq(r2.appUntil, 2_800_000)
    let jumped = T3Lock.Clock(wall: 5_000_000, mono: 110_000, boot: "A")
    let r3 = T3Lock.step(record: r2, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: s0, clock: jumped)!
    eq(r3.appUntil, 5_000_000 + 1_740_000)
    let back = T3Lock.Clock(wall: 500_000, mono: 110_000, boot: "A")
    eq(T3Lock.step(record: r2, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: s0, clock: back)!.appUntil, 2_800_000)
    let rebooted = T3Lock.Clock(wall: 5_000_000, mono: 1_000, boot: "B")
    eq(T3Lock.step(record: r2, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: s0, clock: rebooted), nil)
    let rebootedEarly = T3Lock.Clock(wall: 2_000_000, mono: 1_000, boot: "B")
    eq(T3Lock.step(record: r2, appUntil: nil, lockdown: .none, phoneLock: nil, current: s0, clock: rebootedEarly)!.appUntil, 2_800_000)
    eq(T3Lock.step(record: r2, appUntil: nil, lockdown: .none, phoneLock: nil, current: s0, clock: later)!.appUntil, 2_800_000)
    let extended = T3Lock.step(record: r2, appUntil: 4_600_000, lockdown: .none, phoneLock: nil, current: s0, clock: later)!
    eq(extended.appUntil, 4_600_000)
    eq(extended.settings.browser, false)
    let phoneLock = T3Lock.PhoneLock(until: 2_800_000, byLockdown: false, startedAt: 900_000, settings: s0)
    let fromPhone = T3Lock.step(record: r1, appUntil: 2_800_000, lockdown: .none, phoneLock: phoneLock, current: cur, clock: later)!
    eq(fromPhone.startedAt, 900_000)
    eq(fromPhone.settings, s0)
    let byLd = T3Lock.step(record: nil, appUntil: nil, lockdown: T3Lock.Cover(covers: true, until: nil), phoneLock: nil, current: cur, clock: clock)!
    eq(byLd.appUntil, 0)
    let ended = T3Lock.Clock(wall: 2_900_000, mono: 1_950_000, boot: "A")
    eq(T3Lock.step(record: r1, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: s0, clock: ended), nil)

    let f1 = T3Lock.fileState(record: r1, lockdown: .none, current: s0, lockMinutes: 30, clock: clock)
    eq(f1, T3Lock.FileState(locked: true, until: 2_800_000, byLockdown: false, startedAt: 1_000_000, settings: unlockedAssistant(cur), lockMinutes: 30))
    let j1 = f1.json(writtenAt: 7)
    eq(j1["v"] as? Int, 1)
    eq(j1["locked"] as? Bool, true)
    eq((j1["until"] as? NSNumber)?.int64Value, 2_800_000)
    eq(j1["writtenAt"] as? Ms, 7)
    eq(j1["lockMinutes"] as? Int, 30)
    eq((j1["settings"] as? [String: Any])?["browser"] as? Bool, false)
    eq(Set(j1.keys), ["v", "locked", "until", "byLockdown", "startedAt", "settings", "lockMinutes", "writtenAt", "assistant"])
    let parsed = (try? JSONSerialization.jsonObject(with: f1.data(writtenAt: 7))) as? [String: Any]
    eq((parsed?["until"] as? NSNumber)?.int64Value, 2_800_000)
    let fManual = T3Lock.fileState(record: r1, lockdown: T3Lock.Cover(covers: true, until: nil), current: s0, lockMinutes: 30, clock: clock)
    eq(fManual.until, nil)
    eq(fManual.byLockdown, true)
    check(fManual.json(writtenAt: 0)["until"] is NSNull, "until null")
    eq(T3Lock.fileState(record: r1, lockdown: T3Lock.Cover(covers: true, until: 9_000_000), current: s0, lockMinutes: 30, clock: clock).until, 9_000_000)
    eq(T3Lock.fileState(record: r1, lockdown: T3Lock.Cover(covers: true, until: 2_000_000), current: s0, lockMinutes: 30, clock: clock).until, 2_800_000)
    let off = T3Lock.fileState(record: nil, lockdown: .none, current: s0, lockMinutes: 45, clock: clock)
    eq(off.locked, false)
    eq(off.until, nil)
    eq(off.lockMinutes, 45)

    let others = [AppLock(until: 2_000_000, bundle: "com.hnc.Discord", sites: ["discord.com"]),
                  AppLock(until: 3_000_000, sites: ["reddit.com"], tv: "Reddit"),
                  AppLock(until: 4_000_000, bundle: "com.t3tools.t3mod"),
                  AppLock(until: 500, bundle: "com.old.App")]
    eq(T3Lock.lockedApps(others, t3Until: 4_000_000, names: ["com.hnc.Discord": "Discord"], now: 1_000_000),
       [T3Lock.Locked(name: "Discord", until: 2_000_000), T3Lock.Locked(name: "Reddit", until: 3_000_000), T3Lock.Locked(name: "T3", until: 4_000_000)])
    eq(T3Lock.lockedApps([], t3Until: nil, names: [:], now: 0), [])
    eq(T3Lock.menuTitle(lockMinutes: 30, locked: false), "Lock T3 · 30m")
    eq(T3Lock.menuTitle(lockMinutes: 30, locked: true), "Lock T3 · +30m")
    let at = { (ms: Ms) in "t\(ms)" }
    eq(T3Lock.blockLines(cover: T3Lock.Cover(covers: true, until: nil), appUntil: 5_000, time: at), ["Until lockdown is turned off"])
    eq(T3Lock.blockLines(cover: T3Lock.Cover(covers: true, until: 3_000), appUntil: 5_000, time: at), ["Until t5000"])
    eq(T3Lock.blockLines(cover: .none, appUntil: 5_000, time: at), ["Until t5000"])
    eq(T3Lock.blockLines(cover: .none, appUntil: nil, time: at), [])
    eq(T3Lock.menuTitle(lockMinutes: 60, locked: false), "Lock T3 · 1h")
}

do {
    let id = AssistantLockdown.id
    eq(BlockItem.id(.app, AssistantLockdown.name), id)
    func list(_ state: BlockItems.State, _ device: BlockDevice = .mac) -> [String: BlockItem] {
        BlockItems.setState([:], kind: .app, name: AssistantLockdown.name, device: device, state: state, now: 1, pkg: AssistantLockdown.pkg)
    }
    func blocked(_ items: [String: BlockItem], paired: Bool = true, blocking: Bool = true, onBreak: Bool = false, breaksOn: Bool = true) -> AssistantLockdown.State {
        AssistantLockdown.state(items, paired: paired, blocking: blocking, onBreak: onBreak, breaksOn: breaksOn, until: 9_000)
    }
    eq(blocked(list(.on)), AssistantLockdown.State(blocked: true, until: 9_000, breaks: true))
    eq(blocked(list(.on), breaksOn: false), AssistantLockdown.State(blocked: true, until: 9_000, breaks: false))
    eq(blocked(list(.hard)), AssistantLockdown.State(blocked: true, until: 9_000, breaks: false))
    eq(blocked(list(.on), blocking: false, onBreak: true), .open)
    eq(blocked(list(.hard), blocking: false, onBreak: true), AssistantLockdown.State(blocked: true, until: 9_000, breaks: false))
    eq(blocked(list(.on), blocking: false), .open)
    eq(blocked(list(.on), paired: false), .open)
    eq(blocked(list(.on, .phone)), .open)
    let matched = BlockItems.matched(list(.on))
    check(matched[id]!.mac, "the Mac switch survives matching")
    check(!matched[id]!.tv, "no TV switch")
    var carrying = list(.on)
    carrying[id]!.bundle = "x.assistant"
    eq(BlockItems.macApps(carrying), [])
    eq(BlockItems.macHardApps(carrying), [])

    check(AssistantLockdown.refusesChange(id, from: .on, to: .off, held: true), "untick while held")
    check(AssistantLockdown.refusesChange(id, from: .hard, to: .on, held: true), "held to on while held")
    check(!AssistantLockdown.refusesChange(id, from: .off, to: .on, held: true), "stricter while held")
    check(!AssistantLockdown.refusesChange(id, from: .on, to: .off, held: false), "free with every lock off")
    check(!AssistantLockdown.refusesChange("a_reddit", from: .on, to: .off, held: true), "other items keep their rules")

    let clock = T3Lock.Clock(wall: 1_000_000, mono: 50_000, boot: "A")
    var all = T3Lock.Settings(); all.paReplies = true
    let fresh = T3Lock.step(record: nil, appUntil: 2_800_000, lockdown: .none, phoneLock: nil, current: all, clock: clock)!
    eq(fresh.settings.paReplies, false)
    let phoneLock = T3Lock.PhoneLock(until: 2_800_000, byLockdown: false, startedAt: 1_000_000, settings: all)
    eq(T3Lock.step(record: fresh, appUntil: 2_800_000, lockdown: .none, phoneLock: phoneLock, current: all, clock: clock)!.settings.paReplies, true)
    eq(T3Lock.Settings(json: [String: Any]())!.paReplies, true)

    let file = T3Lock.fileState(record: nil, lockdown: .none, current: T3Lock.Settings(), lockMinutes: 30, clock: clock,
                                assistant: blocked(list(.on)))
    let written = file.json(writtenAt: 1)["assistant"] as! [String: Any]
    eq(written["blocked"] as! Bool, true)
    eq((written["until"] as! NSNumber).int64Value, 9_000)
    eq(written["breaks"] as! Bool, true)
    let closed = T3Lock.fileState(record: nil, lockdown: .none, current: T3Lock.Settings(), lockMinutes: 30, clock: clock).json(writtenAt: 1)["assistant"] as! [String: Any]
    eq(closed["blocked"] as! Bool, false)
    check(closed["until"] is NSNull, "no end when open")
}

do {
    let t: Ms = 1_000_000
    var s = PhoneState()
    s.manual = true
    s.challenge = Challenge(type: .never)
    let end = Command(type: .end, at: t)
    check(Lockdown.effective(phone: s, pending: [end], now: t).manual, "never: end does nothing")
    let easier = Command(type: .set, at: t, key: LockdownSettings.challenge, value: "TAPS:1")
    check(Lockdown.effective(phone: s, pending: [easier, end], now: t).manual, "never: can't be made easier first")
    s.challenge = Challenge(type: .taps, amount: 10)
    check(!Lockdown.effective(phone: s, pending: [end], now: t).manual, "taps: ends after the unlock")
    let harder = Command(type: .set, at: t, key: LockdownSettings.challenge, value: "NEVER:0")
    check(Lockdown.effective(phone: s, pending: [harder, end], now: t).manual, "made never, then end")
    var timed = PhoneState()
    timed.timedUntil = t + 60_000
    timed.challenge = Challenge(type: .taps, amount: 10)
    eq(Lockdown.effective(phone: timed, pending: [easier], now: t).challenge.amount, 10)
    timed.timedUntil = 0
    eq(Lockdown.effective(phone: timed, pending: [easier], now: t).challenge.amount, 1)

    eq(LeaveRule.decide(PhoneState(), phoneOn: false, now: t), .free)
    eq(LeaveRule.decide(PhoneState(), phoneOn: true, now: t), .unlock)
    eq(LeaveRule.decide(s, phoneOn: true, now: t), .unlock)
    s.timedUntil = t + 5
    eq(LeaveRule.decide(s, phoneOn: true, now: t), .locked(until: t + 5))
    var app = PhoneState()
    app.appLocks = [AppLock(until: t + 9, bundle: "x"), AppLock(until: t - 9, bundle: "y")]
    eq(LeaveRule.decide(app, phoneOn: false, now: t), .locked(until: t + 9))
    check(!LeaveRule.held(app, phoneOn: false, now: t + 10), "app lock over")
}

do {
    var g = TapGuard()
    check(g.counts(at: 1000, source: 0), "first click")
    check(g.counts(at: 1150, source: 0), "a person's pace")
    check(!g.counts(at: 1200, source: 0), "too fast")
    check(!g.counts(at: 1400, source: 501), "posted by a program")
    var even = TapGuard()
    var counted = 0
    for i in 0..<100 where even.counts(at: 1000 + Ms(i) * 100, source: 0) { counted += 1 }
    check(counted <= 8, "evenly timed clicks stop counting, got \(counted)")
    var person = TapGuard()
    let gaps: [Ms] = [140, 155, 131, 162, 149, 170, 138, 144, 151, 160, 133, 147]
    var at: Ms = 1000
    check(person.counts(at: at, source: 0), "person starts")
    for gap in gaps { at += gap; check(person.counts(at: at, source: 0), "person at \(at)") }
}

do {
    let browser: [String: Any] = ["CFBundleURLTypes": [["CFBundleURLSchemes": ["http", "https"]]],
                                  "CFBundleDocumentTypes": [["LSItemContentTypes": ["public.html"]]]]
    let old: [String: Any] = ["CFBundleURLTypes": [["CFBundleURLSchemes": ["HTTPS"]]], "CFBundleDocumentTypes": [["CFBundleTypeExtensions": ["html"]]]]
    let player: [String: Any] = ["CFBundleURLTypes": [["CFBundleURLSchemes": ["https"]]], "CFBundleDocumentTypes": [["CFBundleTypeExtensions": ["mp4"]]]]
    let editor: [String: Any] = ["CFBundleDocumentTypes": [["LSItemContentTypes": ["public.html"]]]]
    check(BrowserRule.isBrowser(browser) && BrowserRule.isBrowser(old), "browsers")
    check(!BrowserRule.isBrowser(player) && !BrowserRule.isBrowser(editor) && !BrowserRule.isBrowser([:]), "not browsers")
    check(BrowserRule.unknown(id: "new.browser", info: browser, known: ["com.apple.Safari"]), "unknown")
    check(!BrowserRule.unknown(id: "com.apple.Safari", info: browser, known: ["com.apple.Safari"]), "known")
    check(!BrowserRule.unknown(id: "com.t3tools.t3mod", info: browser, known: []) && !BrowserRule.unknown(id: "com.t3tools.t3code", info: browser, known: []), "never T3")
}

do {
    let key = String(repeating: "a", count: 40)
    let kept = Pairing(url: "https://example.firebaseio.com", key: key)
    let backup = try? JSONEncoder().encode(kept)
    eq(Pairing.kept(url: nil, key: "", backup: backup), kept)
    eq(Pairing.kept(url: "https://other.firebaseio.com", key: key, backup: backup)?.url, "https://other.firebaseio.com")
    eq(Pairing.kept(url: nil, key: nil, backup: nil), nil)
    eq(Pairing.kept(url: nil, key: nil, backup: Data("{}".utf8)), nil)
}

// `LockdownChecks live <dbUrl> <key>`: reads the phone's state and streams it briefly. Writes nothing.
let args = CommandLine.arguments
if args.count == 4, args[1] == "live" {
    let db = Firebase(url: args[2], key: args[3])
    let sem = DispatchSemaphore(value: 0)
    Task {
        do {
            let value = try await db.get("phone")
            let phone = PhoneState(json: value)
            print("GET phone:", phone.map { "manual=\($0.manual) timedUntil=\($0.timedUntil) windows=\($0.windows.count) sites=\($0.sites) challenge=\($0.challenge.encoded)" } ?? "nothing")
            if let phone { print("Status now:", Lockdown.status(phone, now: Date().ms)) }
            let streamed = Task {
                try await db.stream("phone") { v in print("stream event -> sites:", PhoneState(json: v)?.sites ?? []) }
            }
            try await Task.sleep(nanoseconds: 6_000_000_000)
            streamed.cancel()
        } catch { print("live error:", error); failures += 1 }
        sem.signal()
    }
    sem.wait()
}

print(failures == 0 ? "All checks passed" : "\(failures) failed")
exit(failures == 0 ? 0 : 1)
