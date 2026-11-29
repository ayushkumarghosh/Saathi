import unittest
from fastapi import HTTPException
from pydantic import ValidationError
from server.main import Advice, Control, Screen, Turn, checked


class AdviceTests(unittest.TestCase):
    def test_ordinary_field_metadata_and_old_controls(self):
        field = Control(id="c1", label="Destination", role="TextField", actionable=True, states=["focused"])
        screen = Screen(surface="app", headings=["Trip"], controls=[field], scrollable=False)
        tap = Advice(kind="highlight", targetId="c1", gesture="tap", message="Enter your destination.")
        self.assertEqual(checked(tap, screen), tap)
        question = Advice(kind="clarify", targetId=None, gesture=None, message="What appears in the field?")
        confirmed = ["User confirmed they finished typing in Destination. The value was not observed."]
        self.assertIn("Reply yes or no", checked(question, screen, confirmed).message)
        with self.assertRaises(HTTPException):
            checked(tap.model_copy(update={"kind": "sign_in"}), screen)
        self.assertEqual(self.screen.controls[0].states, [])
        with self.assertRaises(ValidationError):
            Control.model_validate({**field.model_dump(), "states": ["arbitrary field contents"]})

    def setUp(self):
        self.screen = Screen(headings=["Settings"], scrollable=False, controls=[
            Control(id="c0", label="Example", role="Button", actionable=True)])

    def test_sign_in_is_a_validated_tap(self):
        entry = Advice(kind="sign_in", targetId="c0", gesture="tap", message="Tap to sign in privately.")
        self.assertEqual(checked(entry, self.screen), entry)
        for changes in ({"targetId": None}, {"targetId": "c99"}, {"gesture": "swipe_down"}):
            with self.subTest(changes=changes), self.assertRaises(HTTPException):
                checked(entry.model_copy(update=changes), self.screen)
        with self.assertRaises(HTTPException):
            checked(entry, self.screen.model_copy(update={"surface": "navigation"}))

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

    def test_scroll_at_list_boundary(self):
        self.screen.scrollable = True
        self.screen.scrollGestures = ["swipe_down"]
        advice = Advice(kind="scroll", targetId=None, message="Swipe down.", gesture="swipe_down")
        self.assertEqual(checked(advice, self.screen), advice)
        with self.assertRaises(HTTPException):
            checked(advice.model_copy(update={"gesture": "swipe_up"}), self.screen)
        self.screen.scrollGestures = []
        with self.assertRaises(HTTPException):
            checked(advice, self.screen)

    def test_cross_app_and_home_gesture(self):
        turn = Turn.model_validate({"goal": "Find the stopwatch", "screen": {
            **self.screen.model_dump(), "surface": "app"}})
        self.assertEqual(turn.screen.surface, "app")
        home = Screen(surface="navigation", headings=["Saathi"], controls=[
            Control(id="c0", label="Home", role="SwipeUpGesture", actionable=True)], scrollable=False)
        swipe = Advice(kind="highlight", targetId="c0", message="Swipe up to go Home.", gesture="swipe_up")
        self.assertEqual(checked(swipe, home), swipe)
        with self.assertRaises(HTTPException):
            checked(swipe.model_copy(update={"gesture": "tap"}), home)
