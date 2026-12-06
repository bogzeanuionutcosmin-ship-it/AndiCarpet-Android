import importlib.util
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location('fenix_test', Path(__file__).with_name('android-test.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class UI(unittest.TestCase):
    def test_exact_visible_match(self):
        tree = ET.fromstring('''<hierarchy>
        <node text="Download" enabled="false" bounds="[1,2][3,4]"/>
        <node text="Download another file" bounds="[10,20][30,40]"/>
        <node content-desc="Download" visible-to-user="false" bounds="[1,2][3,4]"/>
        <node content-desc="Download" bounds="[10,20][50,80]"/>
        </hierarchy>''')
        self.assertEqual(module.target(tree, ('download',)), (30, 50))
        self.assertIsNone(module.target(tree, ('another file',)))

    def test_continue_is_only_first_run_terms(self):
        tree = ET.fromstring('<hierarchy><node text="Continue" bounds="[0,0][100,100]"/></hierarchy>')
        self.assertIsNone(module.onboarding_point(tree))
        ET.SubElement(tree, 'node', {'package': module.PACKAGE, 'content-desc': 'By continuing, you agree to the Firefox Terms of Use.'})
        self.assertEqual(module.onboarding_point(tree), (50, 50))

    def test_default_browser_dialog_is_declined(self):
        tree = ET.fromstring('<hierarchy><node text="Cancel" bounds="[0,0][100,100]"/></hierarchy>')
        self.assertIsNone(module.onboarding_point(tree))
        ET.SubElement(tree, 'node', {'text': 'Set Firefox as your default browser app?'})
        self.assertEqual(module.onboarding_point(tree), (50, 50))

    def test_empty_bounds(self):
        tree = ET.fromstring('<hierarchy><node text="Skip" bounds="[0,0][0,0]"/></hierarchy>')
        self.assertIsNone(module.target(tree, ('Skip',)))


if __name__ == '__main__':
    unittest.main()
