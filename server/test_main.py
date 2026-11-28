import unittest
from fastapi import HTTPException
from pydantic import ValidationError
from server.main import Advice, Control, Screen, Turn, checked


class AdviceTests(unittest.TestCase):
    def setUp(self):
        self.screen = Screen(headings=["Settings"], scrollable=False, controls=[
            Control(id="c0", label="Example", role="Button", actionable=True)])

    def test_only_visible_actionable_targets(self):
        advice = Advice(kind="highlight", targetId="c0", message="Tap Example.")
        self.assertEqual(checked(advice, self.screen), advice)
        self.screen.controls[0].actionable = False
        with self.assertRaises(HTTPException):
            checked(advice, self.screen)

    def test_invalid_model_steps(self):
        for kind, target in [("scroll", None), ("info", "c0"), ("highlight", "c1")]:
            with self.subTest(kind=kind), self.assertRaises(HTTPException):
                checked(Advice(kind=kind, targetId=target, message="Next step"), self.screen)

    def test_refusal_and_duplicate_ids(self):
        with self.assertRaises(HTTPException):
            checked(None, self.screen)
        self.screen.controls *= 2
        with self.assertRaises(ValidationError):
            Turn(goal="Change a setting", screen=self.screen)
