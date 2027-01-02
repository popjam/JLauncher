import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
from test_jlauncher import run  # noqa: E402
from test_queue import phone_db, MS  # noqa: E402

A = J.A
OPS, PHONE_ONLY = J.Q.load_ops()


def sample(act, name, t):
    b = A.bare(t)
    if act.op == "home.drawing.place":
        return ["0.5"]
    if name == "date":
        return ["today"]
    if name == "cents":
        return ["12.50"]
    if name == "direction":
        return ["in"]
    if name == "changes" and act.op == "money.move.edit":
        return ["who=Alex"]
    if name == "time":
        return ["today", "10:00"]
    if b in ("int",):
        return ["1"]
    if b == "number":
        return ["1.5"]
    if b == "bool":
        return ["on"]
    if b == "list":
        return ["a", "b"]
    if b == "object":
        return ["k=v"]
    return ["x"]


def argv_for(act):
    types = OPS[act.op].get("args") or {}
    argv = [act.cmd, act.verb]
    for name in act.pos:
        if name in types:
            argv += sample(act, name, types[name])
    if act.rest:
        argv += ["who=New" if act.op == "money.move.edit" else "name=New"]
    for name, t in types.items():
        if name in act.pos or name in act.fixed or name == act.rest or A.optional(t):
            continue
        if name == "text":
            argv += ["--text", "Hello."]
        else:
            argv += ["--" + A.kebab(name)] + sample(act, name, t)[:1]
    return argv


def state_db(**phone):
    db = phone_db(**phone)
    db.data["assistant"]["state"] = {
        "places": {"at": MS - 60_000, "hash": "P", "places": [
            {"id": 9, "name": "Gym", "hash": "h9", "lockdown": False},
            {"id": 11, "name": "Gym car park", "hash": "h11"},
            {"id": 7, "name": "Home", "hash": "h7"}]},
        "apps": {"at": MS, "installed": [
            {"package": "com.reddit.frontpage", "label": "Reddit", "hash": "ra"},
            {"package": "com.whatsapp", "label": "WhatsApp", "user": "10", "hash": "wa"}]},
        "people": {"at": MS, "list": "list.people", "people": [{"key": "p:sam", "name": "Sam", "hash": "s1"},
                                                                {"key": "p:sue", "name": "Sue Smith"}]},
        "lists": {"at": MS, "lists": [{"id": "stats", "name": "Stats", "rows": [{"key": "sleep", "name": "Sleep"},
                                                                                  {"key": "steps", "name": "Steps"}]}]},
        "money": {"at": MS, "purchases": [{"id": "pu1", "name": "Chemist A$9.34", "hash": "m1"}],
                  "moves": [
                      {"id": "k1@1", "name": "Alex $50.00 in 2026-12-21", "direction": "in", "kind": "transfer", "who": "Alex", "cents": 5000, "date": "2026-12-21", "time": MS, "hash": "mv1"},
                      {"id": "k2@1", "name": "Sam $50.00 sent 2026-12-21", "direction": "sent", "kind": "payment", "who": "Sam", "cents": 5000, "date": "2026-12-21", "time": MS - 60_000, "hash": "mv2"},
                      {"id": "k3@1", "name": "Rent $9.00 sent 2026-10-01", "direction": "sent", "who": "Rent", "cents": 900, "date": "2026-10-01", "time": 1}],
                  "unrecognised": [{"id": "k4@1", "name": "$7.00 unknown 2026-12-20", "direction": "unknown", "cents": 700, "date": "2026-12-20", "text": "Something about $7.00", "hash": "mv4"}]},
        "home": {"at": MS, "pages": 2, "slots": [{"page": 1, "slot": 1, "label": "Phone", "package": "com.phone"}]},
        "tama": {"at": MS, "name": "Pip", "age": 4, "hungry": True},
        "defensive": {"at": MS, "on": True, "habits": ["screen", "late"]},
    }
    return db


class Coverage(unittest.TestCase):
    def test_every_op_is_reachable(self):
        missing = sorted(set(OPS) - set(A.reachable(OPS)))
        self.assertEqual(missing, [], "ops in ops.json with no CLI action: wire them in areas.ACTS or ROUTED")

    def test_table_has_no_stale_ops(self):
        stale = sorted({a.op for a in A.ACTS if a.op not in OPS} | {op for op in A.ROUTED if op not in OPS})
        self.assertEqual(stale, [], "areas.py names ops that ops.json no longer has")

    def test_every_action_runs_and_queues_its_op(self):
        for act in A.ACTS:
            with self.subTest(action="%s %s" % (act.cmd, act.verb)):
                db = phone_db()
                code, out, _ = run(argv_for(act), db=db)
                self.assertEqual(code, 0, "%s -> %s" % (argv_for(act), out))
                body = db.calls[-1][2]
                self.assertEqual(body["op"], act.op)
                self.assertTrue(set(body["args"]) <= set(OPS[act.op]["args"]), body["args"])
                for k, v in act.fixed.items():
                    if not str(v).startswith("@"):
                        self.assertEqual(body["args"][k], v)

    def test_help_lists_every_action(self):
        text = J.help_text(OPS)
        for act in A.ACTS:
            self.assertIn("%s %s" % (act.cmd, act.verb), text)
        for how in A.ROUTED.values():
            self.assertIn(how.split()[-1], text)
        for cmd in ("phone", "changes", "undo", "unlock", "settings find", "tama", "defensive settings"):
            self.assertIn(cmd, text)

    def test_phone_only_list_has_reasons(self):
        self.assertTrue(PHONE_ONLY)
        for p in PHONE_ONLY:
            self.assertTrue(p.get("what") and p.get("why"))


class Drawing(unittest.TestCase):
    def test_place_and_reset(self):
        code, out, db = run(["drawing", "place", "0.25", "0.5"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"x": 0.25, "y": 0.5})
        code, out, db = run(["drawing", "place", "reset"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {})

    def test_speak(self):
        code, out, db = run(["drawing", "speak"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual((db.calls[-1][2]["op"], db.calls[-1][2]["args"]), ("home.drawing.speak", {}))
        db = state_db()
        db.data["assistant"]["state"]["home"]["bubble"] = {"ready": 1, "spokeAt": 0, "asked": False}
        code, out, _ = run(["drawing"], db=db)
        self.assertNotIn("lockdown", out.lower())
        bubble = db.data["assistant"]["state"]["home"]["bubble"]
        bubble["rest"] = {"on": True, "minutes": 90}
        bubble["lockdown"] = {"on": True, "earns": True, "minutes": 60, "left": 2, "nextAt": 1766700000000}
        out = run(["drawing"], db=db)[1]
        self.assertIn("Lines left in this lockdown: 2, the next at ", out)
        self.assertIn("one for each 1 hour off the phone", out)
        self.assertIn("Happier off the phone: one stage for each 90 minutes", out)
        bubble["lockdown"] = {"on": False, "earns": True, "minutes": 120}
        self.assertIn("one for each 2 hours off the phone", run(["drawing"], db=db)[1])
        bubble["lockdown"] = {"on": True, "earns": False, "minutes": 60}
        self.assertIn("not limited", run(["drawing"], db=db)[1])
        code, out, _ = run(["drawing"], db=db)
        self.assertIn("a new line is ready, hasn't spoken yet", out)

    def test_mix(self):
        for word, on in (("on", True), ("off", False)):
            code, out, db = run(["drawing", "mix", word], db=state_db())
            self.assertEqual(code, 0, out)
            self.assertEqual((db.calls[-1][2]["op"], db.calls[-1][2]["args"]), ("home.drawing.mix", {"on": on}))
        for mix, words in (({}, "none shown yet"), ({"last": "Teapot + Bonnet"}, "off, last was Teapot + Bonnet"),
                           ({"on": "Teapot + Bonnet", "until": 9e12, "last": "Teapot + Bonnet"}, "Picture mix: Teapot + Bonnet until")):
            db = state_db()
            db.data["assistant"]["state"]["home"]["mix"] = mix
            code, out, _ = run(["drawing", "mix"], db=db)
            self.assertEqual(code, 0, out)
            self.assertIn(words, out)

    def test_place_needs_both_in_range(self):
        for argv in (["drawing", "place"], ["drawing", "place", "0.5"], ["drawing", "place", "2", "0.5"]):
            code, out, db = run(argv, db=state_db())
            self.assertEqual(code, 2, out)
            self.assertEqual(db.calls, [])

    def test_size_sign_and_switch_are_settings(self):
        schema = [
            {"id": "home.drawing", "label": "Assistant drawing", "page": ["Settings", "Home screen"], "type": "bool", "value": True},
            {"id": "home.drawingSize", "label": "Size", "page": ["Settings", "Home screen"], "type": "choice", "value": "large",
             "choices": [{"value": "large", "label": "Large"}, {"value": "xlarge", "label": "Extra large"}]},
            {"id": "home.drawingBadge", "label": "Unread badge", "page": ["Settings", "Home screen"], "type": "choice", "value": "dot",
             "choices": [{"value": "dot", "label": "Dot"}, {"value": "number", "label": "Number"}, {"value": "off", "label": "Off"}]},
            {"id": "home.faces", "label": "Faces", "page": ["Settings", "Home screen"], "type": "choice", "value": "assistant",
             "choices": [{"value": "assistant", "label": "Assistant"}, {"value": "plain", "label": "Plain"}]},
            {"id": "home.drawingSky", "label": "Weather sky", "page": ["Settings", "Home screen"], "type": "bool", "value": True},
            {"id": "home.drawingGlass", "label": "Glass circle", "page": ["Settings", "Home screen"], "type": "bool", "value": True},
            {"id": "home.skyHot", "label": "Hot from", "page": ["Settings", "Home screen"], "type": "int", "value": 35, "min": 20, "max": 50},
            {"id": "home.skyFrosty", "label": "Frosty from", "page": ["Settings", "Home screen"], "type": "int", "value": 2, "min": -20, "max": 10},
            {"id": "home.skyWindy", "label": "Windy from", "page": ["Settings", "Home screen"], "type": "int", "value": 40, "min": 20, "max": 100},
            {"id": "home.scene", "label": "Scene", "page": ["Settings", "Home screen"], "type": "bool", "value": True},
            {"id": "home.sceneLock", "label": "Lockdown", "page": ["Settings", "Home screen"], "type": "bool", "value": True},
            {"id": "home.sceneAppointment", "label": "Appointments", "page": ["Settings", "Home screen"], "type": "bool", "value": True},
            {"id": "home.sceneVisitDays", "label": "Visits every", "page": ["Settings", "Home screen"], "type": "int", "value": 3, "min": 1, "max": 30},
            {"id": "home.sceneAppointmentMinutes", "label": "Suitcase from", "page": ["Settings", "Home screen"], "type": "int", "value": 60, "min": 5, "max": 240},
            {"id": "home.sceneSleepMinutes", "label": "Back to sleep after", "page": ["Settings", "Home screen"], "type": "int", "value": 10, "min": 1, "max": 120},
            {"id": "home.bubbleSize", "label": "Bubble size", "page": ["Settings", "Home screen"], "type": "choice", "value": "medium",
             "choices": [{"value": "medium", "label": "Medium"}, {"value": "large", "label": "Large"}]},
        ]
        for argv, sent in ((["drawing", "off"], ("home.drawing", False)), (["drawing", "size", "extra", "large"], ("home.drawingSize", "xlarge")),
                           (["drawing", "sign", "count"], ("home.drawingBadge", "number")), (["drawing", "sign", "none"], ("home.drawingBadge", "off")),
                           (["drawing", "faces", "plain"], ("home.faces", "plain")), (["drawing", "sky", "off"], ("home.drawingSky", False)),
                           (["drawing", "glass", "off"], ("home.drawingGlass", False)),
                           (["drawing", "hot", "38"], ("home.skyHot", 38)), (["drawing", "frosty", "-2"], ("home.skyFrosty", -2)),
                           (["drawing", "windy", "50"], ("home.skyWindy", 50)),
                           (["drawing", "scene", "off"], ("home.scene", False)), (["drawing", "scene", "lock", "off"], ("home.sceneLock", False)),
                           (["drawing", "scene", "appointments", "off"], ("home.sceneAppointment", False)),
                           (["drawing", "scene", "visit-days", "5"], ("home.sceneVisitDays", 5)),
                           (["drawing", "scene", "suitcase", "90"], ("home.sceneAppointmentMinutes", 90)),
                           (["drawing", "scene", "sleep", "20"], ("home.sceneSleepMinutes", 20)), (["drawing", "bubble", "large"], ("home.bubbleSize", "large"))):
            db = state_db()
            db.data["assistant"]["schema"]["settings"] = schema
            code, out, _ = run(argv, db=db)
            self.assertEqual(code, 0, out)
            self.assertEqual(db.calls[-1][2]["args"], {"id": sent[0], "value": sent[1]})
        db = state_db()
        db.data["assistant"]["schema"]["settings"] = schema
        db.data["assistant"]["state"]["home"]["drawing"] = {"x": 0.5, "y": 0.25}
        code, out, _ = run(["drawing"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("x 0.5, y 0.25", out)
        self.assertIn("Large", out)


class Names(unittest.TestCase):
    def test_place_by_words_sends_id_and_expect(self):
        code, out, db = run(["places", "edit", "home", "name=House", "range=150"], db=state_db())
        self.assertEqual(code, 0, out)
        body = db.calls[-1][2]
        self.assertEqual(body["args"], {"place": 7, "changes": {"name": "House", "range": 150}})
        self.assertEqual(body["expect"], "h7")
        self.assertIn("place Home", out)

    def test_ambiguous_place_lists_and_fails(self):
        code, out, db = run(["places", "delete", "gy"], db=state_db())
        self.assertEqual(code, 2)
        self.assertIn("Gym (9)", out)
        self.assertIn("Gym car park (11)", out)
        self.assertEqual(db.calls, [])

    def test_app_by_label_takes_user(self):
        code, out, db = run(["apps", "hide", "whatsapp"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"package": "com.whatsapp", "user": "10"})
        self.assertEqual(db.calls[-1][2]["expect"], "wa")
        self.assertEqual(run(["limits", "set", "instagram", "--minutes", "30"], db=state_db())[0], 2)

    def test_people_and_lists_rows(self):
        code, out, db = run(["people", "hide", "sue"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"list": "list.people", "key": "p:sue", "hidden": True})
        code, out, db = run(["lists", "unhide", "stats", "sleep"], db=state_db())
        self.assertEqual(db.calls[-1][2]["args"], {"list": "stats", "key": "sleep", "hidden": False})
        run(["lists", "order", "stats", "steps", "sleep"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"list": "stats", "keys": ["steps", "sleep"]})

    def test_rename_a_row(self):
        code, out, db = run(["lists", "rename", "stats", "steps", "Walking"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual((db.calls[-1][2]["op"], db.calls[-1][2]["args"]), ("lists.row.rename", {"list": "stats", "key": "steps", "name": "Walking"}))
        db = state_db()
        db.data["assistant"]["state"]["lists"]["lists"][0]["rows"][1] = {"key": "k9", "name": "Walking", "was": "Steps"}
        for words in ("walking", "steps"):
            code, out, db = run(["lists", "rename", "stats", words], db=db)
            self.assertEqual(code, 0, out)
            self.assertEqual(db.calls[-1][2]["args"], {"list": "stats", "key": "k9"})
        code, out, db = run(["people", "rename", "sam", "Sammy"], db=state_db())
        self.assertEqual(db.calls[-1][2]["args"], {"list": "list.people", "key": "p:sam", "name": "Sammy"})

    def test_rename_an_app(self):
        db = state_db()
        app = db.data["assistant"]["state"]["apps"]["installed"][0]
        old, app["was"], app["label"] = app["label"], app["label"], "Renamed app"
        for words in ("renamed app", old):
            code, out, db = run(["apps", "rename", words, "Other"], db=db)
            self.assertEqual(code, 0, out)
            self.assertEqual((db.calls[-1][2]["op"], db.calls[-1][2]["args"]["package"], db.calls[-1][2]["args"]["name"]), ("apps.rename", app["package"], "Other"))

    def test_a_rows_icon(self):
        asked, before = [], A.I.D.ask
        grid = "\n".join(["XXXXXXXXXXX", "X.........X"] * 5 + ["XXX.....XXX"])
        A.I.D.ask = lambda prompt: asked.append(prompt) or grid
        try:
            code, out, db = run(["lists", "icon", "people", "sue", "draw", "a", "red", "hat"], db=state_db())
        finally:
            A.I.D.ask = before
        self.assertEqual(code, 0, out)
        self.assertEqual((db.calls[-1][2]["op"], db.calls[-1][2]["args"]), ("lists.row.icon", {"list": "list.people", "key": "p:sue", "grid": grid}))
        self.assertIn("a red hat", asked[0])
        self.assertNotIn("Sue", asked[0])
        code, out, db = run(["lists", "icon", "stats", "sleep", "reset"], db=state_db())
        self.assertEqual(db.calls[-1][2]["args"], {"list": "stats", "key": "sleep"})
        self.assertEqual(run(["lists", "icon", "stats", "sleep", "draw"], db=state_db())[0], 2)

    def test_lock_a_row(self):
        code, out, db = run(["lists", "lock", "stats", "steps"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["op"], "lists.row.lock")
        self.assertEqual(db.calls[-1][2]["args"], {"list": "stats", "key": "steps"})
        code, out, db = run(["lists", "lock", "stats", "steps", "45"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"list": "stats", "key": "steps", "minutes": 45})
        self.assertNotIn("unlock <list>", J.help_text(OPS))

    def test_without_state_words_pass_through_but_numbers_are_needed(self):
        code, out, db = run(["apps", "hide", "Reddit"], db=phone_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"package": "Reddit"})
        code, out, _ = run(["places", "delete", "gym"], db=phone_db())
        self.assertEqual(code, 2)
        self.assertIn("give the place's number", out)


class Values(unittest.TestCase):
    def test_money_amount_and_time(self):
        code, out, db = run(["money", "add", "$12.5", "Lunch", "--time", "yesterday 13:15", "--category", "Food"], db=state_db())
        self.assertEqual(code, 0, out)
        args = db.calls[-1][2]["args"]
        self.assertEqual(args["cents"], 1250)
        self.assertEqual(args["title"], "Lunch")
        self.assertEqual(args["time"], int(J.dt.datetime(2026, 12, 20, 13, 15, tzinfo=J.ZONE).timestamp() * 1000))
        run(["money", "essential", "chemist"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"purchase": "pu1", "essential": True})

    def test_money_moves(self):
        code, out, db = run(["money", "moves"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertIn("Money in: A$50.00\n  - 2026-12-21 A$50.00 Alex (transfer) · same amount in and out", out)
        self.assertIn("Money sent: A$50.00", out)
        self.assertNotIn("Rent", out)
        self.assertIn("not counted): 1\n  - 2026-12-20 Something about $7.00 [k4@1]", out)
        self.assertIn("Rent", run(["money", "moves", "--days", "90"], db=state_db())[1])
        self.assertEqual(run(["money", "moves"], db=phone_db())[0], 2)

    def test_money_moves_add_and_correct(self):
        code, out, db = run(["money", "move-add", "in", "$1,012.50", "Centrelink", "--time", "yesterday 09:00"], db=state_db())
        self.assertEqual(code, 0, out)
        args = db.calls[-1][2]["args"]
        self.assertEqual((args["direction"], args["cents"], args["who"]), ("in", 101250, "Centrelink"))
        code, out, db = run(["money", "move-edit", "k4@1", "direction=in", "amount=7.50", "who=Alex"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"move": "k4@1", "changes": {"direction": "in", "cents": 750, "who": "Alex"}})
        self.assertEqual(db.calls[-1][2]["expect"], "mv4")
        code, out, db = run(["money", "move-delete", "sam"], db=state_db())
        self.assertEqual(db.calls[-1][2]["args"], {"move": "k2@1"})
        for bad in (["money", "move-add", "sideways", "5"], ["money", "move-add", "in", "0"], ["money", "move-edit", "sam", "colour=red"]):
            self.assertEqual(run(bad, db=state_db())[0], 2)

    def test_card_digits_are_hidden(self):
        self.assertEqual(A.M.hide_card("Shop 1234 · $5.00 with Visa ••9876"), "Shop 1234 · $5.00 with Visa ••")

    def test_lists_and_bools(self):
        code, out, db = run(["limits", "set", "reddit", "--minutes", "30,45", "--gentle", "off"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"package": "com.reddit.frontpage", "minutes": [30, 45], "gentle": False})
        self.assertEqual(run(["limits", "pause", "reddit", "--pause", "maybe"], db=state_db())[0], 2)

    def test_journal_replace_and_delete(self):
        code, out, db = run(["journal", "replace", "yesterday", "--text", "Only this."], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"date": "2026-12-20", "text": "Only this."})
        f = os.path.join(tempfile.mkdtemp(), "note.txt")
        with open(f, "w") as h:
            h.write("From a file.")
        run(["journal", "replace", "today", "--file", f], db=db)
        self.assertEqual(db.calls[-1][2]["args"]["text"], "From a file.")
        run(["journal", "delete", "2026-12-01"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"date": "2026-12-01"})
        self.assertEqual(run(["journal", "replace", "today"], db=db)[0], 2)

    def test_object_as_json(self):
        code, out, db = run(["stats", "edit", "e1", '{"name": "Energy level", "daily": true}'], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"]["changes"], {"name": "Energy level", "daily": True})
        self.assertEqual(run(["stats", "edit", "e1", "nonsense"], db=state_db())[0], 2)


class ReviewFixes(unittest.TestCase):
    def home_db(self):
        db = state_db()
        db.data["assistant"]["state"]["home"] = {"at": MS, "hash": "H", "pages": [{"page": 1, "apps": [
            {"id": "p1s1", "page": 1, "slot": 1, "name": "Phone", "package": "com.phone", "hash": "hs1"},
            {"id": "p1s2", "page": 1, "slot": 2, "empty": True, "hash": "hs2"}]}]}
        return db

    def test_home_ops_expect_the_slot_hash(self):
        db = self.home_db()
        code, out, _ = run(["home", "set", "1", "2", "reddit"], db=db)
        self.assertEqual(code, 0, out)
        body = db.calls[-1][2]
        self.assertEqual(body["args"]["package"], "com.reddit.frontpage")
        self.assertEqual(body["expect"], "hs2")
        for argv in (["home", "rename", "1", "1", "Calls"], ["home", "remove", "1", "1"], ["home", "move", "1", "1", "1", "2"]):
            code, out, _ = run(argv, db=db)
            self.assertEqual(code, 0, out)
            self.assertEqual(db.calls[-1][2]["expect"], "hs1", argv)
        code, out, _ = run(["home", "remove", "2", "1"], db=db)
        self.assertNotIn("expect", db.calls[-1][2])

    def test_home_lists_each_slot(self):
        code, out, _ = run(["home"], db=self.home_db())
        self.assertEqual(code, 0, out)
        self.assertIn("Page 1, slot 1: Phone", out)
        self.assertIn("Page 1, slot 2: empty", out)
        self.assertNotIn("hs1", out)

    def test_money_icon_none_sends_no_icon(self):
        code, out, db = run(["money", "icon", "shop", "Woolworths", "none"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"kind": "shop", "name": "Woolworths"})
        self.assertIn("default icon", out)
        run(["money", "icon", "project", "Massage", "leaf"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"kind": "project", "name": "Massage", "icon": "leaf"})

    def test_essential_auto_sends_null(self):
        code, out, db = run(["money", "essential", "chemist", "auto"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"purchase": "pu1", "essential": None})
        run(["money", "group-essential", "Food", "auto"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"group": "Food", "essential": None})
        run(["money", "group-essential", "Food"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"group": "Food", "essential": True})
        self.assertEqual(run(["money", "not-essential", "chemist", "auto"], db=db)[0], 2)

    def test_night_nowhere_sends_minus_one(self):
        code, out, db = run(["places", "night", "yesterday", "nowhere"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"date": "2026-12-20", "place": -1})
        run(["places", "night", "yesterday", "home"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"date": "2026-12-20", "place": 7})
        run(["places", "night", "yesterday"], db=db)
        self.assertEqual(db.calls[-1][2]["args"], {"date": "2026-12-20"})

    def test_messages_use_plain_names(self):
        code, out, _ = run(["stats", "edit", "e1", "{not json"], db=state_db())
        self.assertEqual(code, 2)
        self.assertIn("Couldn't read those changes.", out)
        act = next(a for a in A.ACTS if a.op == "home.slot.set")
        ns = J.argparse.Namespace(page="1", slot="1", package=None, user=None, label=None)
        with self.assertRaises(A.Refused) as e:
            A.build(J.Ctx(db=state_db(), files={}, now=J.dt.datetime.now(J.ZONE)), act, ns)
        self.assertEqual(str(e.exception), "Give the app.")

    def test_help_wording(self):
        text = J.help_text(OPS)
        self.assertIn("set a shop's, category's or project's icon (leave off for default)", text)
        self.assertIn("mark a subscription (weekly, fortnightly, monthly, yearly)", text)
        self.assertIn("(home, apps, lists, cards, people,", text)
        self.assertIn("money essential <purchase> [auto]", text)


class Gates(unittest.TestCase):
    def test_old_build_refuses_area_actions(self):
        db = state_db()
        db.data["assistant"]["schema"]["ops"] = ["setting.set"]
        code, out, _ = run(["apps", "hide", "reddit"], db=db)
        self.assertEqual(code, 2)
        self.assertIn("newer JLauncher build", out)
        self.assertEqual(db.calls, [])

    def test_switch_off_refuses_area_actions(self):
        code, out, db = run(["places", "delete", "home"], db=state_db(assistantOn=False))
        self.assertEqual(code, 2)
        self.assertIn("turned off on the phone", out)
        self.assertEqual(db.calls, [])


class Reading(unittest.TestCase):
    def test_area_shows_state_with_age(self):
        code, out, _ = run(["places"], db=state_db())
        self.assertEqual(code, 0, out)
        self.assertIn("Places on the phone, as of", out)
        self.assertIn("Gym car park", out)
        self.assertNotIn("h11", out)
        _, out, _ = run(["lists", "show", "stats"], db=state_db())
        self.assertIn("Sleep", out)

    def test_tama_and_defensive(self):
        _, out, _ = run(["tama"], db=state_db())
        self.assertIn("name: Pip", out)
        self.assertIn("hungry: on", out)
        _, out, _ = run(["defensive", "settings"], db=state_db())
        self.assertIn("Defensive mode on the phone", out)
        self.assertIn("screen", out)

    def test_fallback_to_backup_names_its_age(self):
        ms = MS - 3 * 3600_000
        files = {"backup": {"savedAt": ms, "settings": {"APP_NAME_1": "Phone", "APP_NAME_2_P1": "Maps", "HIDDEN_APPS": ["com.a|0"]}}}
        code, out, _ = run(["home"], db=phone_db(), files=files)
        self.assertEqual(code, 0, out)
        self.assertIn("hasn't shared its home yet", out)
        self.assertIn("From the phone's backup of", out)
        self.assertIn("Page 1, slot 1: Phone", out)
        self.assertIn("Page 2, slot 2: Maps", out)
        _, out, _ = run(["apps"], db=phone_db(), files=files)
        self.assertIn("Hidden apps: com.a", out)
        _, out, _ = run(["people"], db=phone_db(), files={})
        self.assertIn("hasn't shared its people yet", out)

    def test_phone_summary(self):
        db = state_db()
        db.data["assistant"]["schema"]["ops"] = [o for o in OPS if o != "money.purchase.add"]
        db.data["assistant"]["schema"]["settings"] = [{"id": "a"}]
        code, out, _ = run(["phone"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("takes %d of the %d assistant actions (not yet: money.purchase.add); 1 settings." % (len(OPS) - 1, len(OPS)), out)
        self.assertIn("Places: last changed today", out)
        self.assertIn("Projects: not shared yet.", out)
        db = phone_db(assistantOn=False)
        del db.data["assistant"]
        _, out, _ = run(["phone"], db=db)
        self.assertIn("turned off on the phone", out)
        self.assertIn("doesn't share settings", out)


if __name__ == "__main__":
    unittest.main()
