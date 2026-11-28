import unittest
from fastapi import HTTPException
from pydantic import ValidationError
from server.main import Advice, Control, Screen, Turn, checked


class AdviceTests(unittest.TestCase):
    def setUp(self):
        self.screen = Screen(headings=["Settings"], scrollable=False, controls=[
            Control(id="c0", label="Example", role="Button", actionable=True)])

    def test_only_visible_actionable_targets(self):
        advice = Advice(kind="highlight", targetId="c0", message="Tap Example.", gesture="tap")
        self.assertEqual(checked(advice, self.screen), advice)
        self.screen.controls[0].actionable = False
        with self.assertRaises(HTTPException):
            checked(advice, self.screen)

    def test_invalid_model_steps(self):
        for kind, target in [("scroll", None), ("info", "c0"), ("highlight", "c1")]:
            with self.subTest(kind=kind), self.assertRaises(HTTPException):
                checked(Advice(kind=kind, targetId=target, message="Next step", gesture=None), self.screen)

    def test_direction_represents_finger_motion(self):
        self.screen.scrollable = True
        swipe = Advice(kind="scroll", targetId=None, message="Swipe up.", gesture="swipe_up")
        self.assertEqual(checked(swipe, self.screen), swipe)
        with self.assertRaises(HTTPException):
            checked(swipe.model_copy(update={"gesture": "tap"}), self.screen)
        self.screen.controls[0].role = "SwipeDownGesture"
        edge = Advice(kind="highlight", targetId="c0", message="Swipe down.", gesture="swipe_down")
        self.assertEqual(checked(edge, self.screen), edge)
        with self.assertRaises(HTTPException):
            checked(edge.model_copy(update={"gesture": "swipe_up"}), self.screen)

    def test_refusal_and_duplicate_ids(self):
        with self.assertRaises(HTTPException):
            checked(None, self.screen)
        self.screen.controls *= 2
        with self.assertRaises(ValidationError):
            Turn(goal="Change a setting", screen=self.screen)
