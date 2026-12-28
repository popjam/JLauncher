import unittest

from test_jlauncher import run
from test_phone_actions import Wake
from test_queue import MS, phone_db

ALL = [{"number": 7, "name": "Panache", "what": "Feathered headpiece", "date": "2026-12-28", "moods": 23, "sounds": 0, "onPhone": True},
       {"number": 8, "name": "Millet", "what": "Cockatiel", "date": "2026-12-28", "moods": 23, "sounds": 23, "onPhone": False}]


def almanac_db():
    db = phone_db()
    db.data["assistant"]["state"] = {"almanac": {"at": MS, "bytes": 350000, "characters": ALL}}
    return db


class Almanac(Wake):
    def test_lists_and_shows(self):
        code, out, _ = run(["almanac"], db=almanac_db())
        self.assertEqual(code, 0, out)
        self.assertIn("2 characters, 342 KB", out)
        self.assertIn("7. Panache (Feathered headpiece), 2026-12-28: 23 moods, no sounds", out)
        code, out, _ = run(["almanac", "show", "millet"], db=almanac_db())
        self.assertIn("23 sounds, still downloading", out)
        self.assertNotIn("Panache", out)

    def test_opens_by_name_number_or_whole(self):
        for argv, args in [(["millet"], {"number": 8}), (["#7", "--moods"], {"number": 7, "moods": True}), ([], {})]:
            db = self.answering(almanac_db(), ok=True, after={"opened": "x"})
            code, out, _ = run(["almanac", "open"] + argv, db=db)
            self.assertEqual(code, 0, out)
            body = self.posted(db)[0]
            self.assertEqual((body["op"], body["args"]), ("almanac.open", args))

    def test_refuses_the_unknown(self):
        self.assertEqual(run(["almanac", "open", "nobody"], db=almanac_db())[0], 2)
        code, out, _ = run(["almanac"], db=phone_db())
        self.assertEqual(code, 2)
        self.assertIn("hasn't shared its Almanac", out)


del Wake

if __name__ == "__main__":
    unittest.main()
