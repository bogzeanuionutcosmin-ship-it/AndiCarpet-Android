import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch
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

    def test_pixel_launcher_anr_recovery_is_exact_and_bounded(self):
        launcher = ET.fromstring("""<hierarchy>
            <node package="android" resource-id="android:id/alertTitle" text="Pixel Launcher isn't responding"/>
            <node package="android" resource-id="android:id/aerr_close" text="Close app" bounds="[16,307][304,355]"/>
        </hierarchy>""")
        ready = ET.fromstring('<hierarchy><node text="Start fixture session" bounds="[10,20][50,80]"/></hierarchy>')
        self.assertEqual(module.launcher_anr_point(launcher), (160, 331))
        with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
              patch.object(module, 'screen', side_effect=(launcher, ready)),
              patch.object(module, 'tap') as tap,
              patch.object(module, 'navigate') as navigate,
              patch.object(module.time, 'sleep')):
            module.wait_label(('Start fixture session',), onboarding=True, press=True)
            self.assertEqual(tap.call_args_list[0].args, ((160, 331),))
            self.assertEqual(tap.call_count, 2)
            navigate.assert_called_once_with('/watch')
        with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
              patch.object(module, 'screen', side_effect=(launcher, launcher)),
              patch.object(module, 'tap') as tap,
              patch.object(module, 'navigate'),
              patch.object(module.time, 'sleep')):
            with self.assertRaisesRegex(AssertionError, 'System ANR'):
                module.wait_label(('Start fixture session',), onboarding=True)
            tap.assert_called_once()
        launcher.find('.//node[@resource-id="android:id/alertTitle"]').set('text', "SHIVA isn't responding")
        self.assertIsNone(module.launcher_anr_point(launcher))
        with (patch.object(module, 'screen', return_value=launcher),
              patch.object(module, 'tap') as tap):
            with self.assertRaisesRegex(AssertionError, "SHIVA isn't responding"):
                module.wait_label(('Start fixture session',), onboarding=True)
            tap.assert_not_called()

    def test_launcher_recovery_never_clicks_on_non_fixture_device(self):
        launcher = ET.fromstring("""<hierarchy>
            <node package="android" resource-id="android:id/alertTitle" text="Pixel Launcher isn't responding"/>
            <node package="android" resource-id="android:id/aerr_close" text="Close app" bounds="[16,307][304,355]"/>
        </hierarchy>""")
        with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'real-device'}),
              patch.object(module, 'screen', return_value=launcher),
              patch.object(module, 'tap') as tap):
            with self.assertRaisesRegex(AssertionError, 'System ANR'):
                module.wait_label(('Start fixture session',), onboarding=True)
            tap.assert_not_called()

    def notification_fixture(self, controller="com.google.android.permissioncontroller"):
        return ET.fromstring(f"""<hierarchy>
            <node package="{controller}"
                  resource-id="com.android.permissioncontroller:id/permission_message"
                  text="Allow SHIVA Browser Preview to send you notifications?"/>
            <node package="{controller}"
                  resource-id="com.android.permissioncontroller:id/permission_allow_button"
                  text="Allow" bounds="[48,335][272,391]"/>
            <node package="{controller}"
                  resource-id="com.android.permissioncontroller:id/permission_deny_button"
                  text="Don’t allow" bounds="[48,395][272,451]"/>
        </hierarchy>""")

    def test_notification_prompt_is_handled_once_on_isolated_preview(self):
        prompt = self.notification_fixture()
        ready = ET.fromstring('<hierarchy><node content-desc="More options" bounds="[10,20][50,80]"/></hierarchy>')
        self.assertEqual(module.notification_permission_point(prompt), (160, 363))
        self.assertEqual(module.notification_permission_point(self.notification_fixture("com.android.permissioncontroller")), (160, 363))
        with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
              patch.object(module, 'PACKAGE', 'org.shiva.video.browserpreview'),
              patch.object(module, 'screen', side_effect=(prompt, ready)),
              patch.object(module, 'tap') as tap,
              patch.object(module.time, 'sleep')):
            module.wait_label(('More options',), press=True)
            self.assertEqual(tap.call_args_list[0].args, ((160, 363),))
            self.assertEqual(tap.call_args_list[1].args, ((30, 50),))
        with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
              patch.object(module, 'PACKAGE', 'org.shiva.video.browserpreview'),
              patch.object(module, 'screen', side_effect=(prompt, prompt)),
              patch.object(module, 'tap') as tap,
              patch.object(module.time, 'sleep')):
            with self.assertRaisesRegex(AssertionError, 'Unexpected notification permission'):
                module.wait_label(('More options',))
            tap.assert_called_once()

    def test_notification_prompt_never_grants_on_other_device_or_package(self):
        prompt = self.notification_fixture()
        for serial, package in (('real-device', 'org.shiva.video.browserpreview'),
                                ('emulator-5554', 'org.mozilla.firefox')):
            with (patch.dict(module.os.environ, {'ANDROID_SERIAL': serial}),
                  patch.object(module, 'PACKAGE', package),
                  patch.object(module, 'screen', return_value=prompt),
                  patch.object(module, 'tap') as tap):
                with self.assertRaisesRegex(AssertionError, 'Unexpected notification permission'):
                    module.wait_label(('More options',))
                tap.assert_not_called()
        prompt.find('.//node[@resource-id="com.android.permissioncontroller:id/permission_message"]').set(
            'text', 'Allow SHIVA Browser Preview to access your contacts?')
        self.assertIsNone(module.notification_permission_point(prompt))
        prompt = self.notification_fixture()
        prompt.find('.//node[@resource-id="com.android.permissioncontroller:id/permission_allow_button"]').set('package', 'fake.app')
        self.assertIsNone(module.notification_permission_point(prompt))
        prompt = self.notification_fixture()
        # Even another recognized system controller may not supply the button
        # for a different controller's dialog.
        prompt.find('.//node[@resource-id="com.android.permissioncontroller:id/permission_allow_button"]').set(
            'package', 'com.android.permissioncontroller')
        self.assertIsNone(module.notification_permission_point(prompt))

    def test_empty_bounds(self):
        tree = ET.fromstring('<hierarchy><node text="Skip" bounds="[0,0][0,0]"/></hierarchy>')
        self.assertIsNone(module.target(tree, ('Skip',)))

    def test_scroller_searches_earlier_rows_and_reverses_at_boundary(self):
        tree = ET.fromstring(f'''<hierarchy>
          <node package="{module.PACKAGE}" scrollable="true" bounds="[0,193][320,616]">
            <node text="Find in page" bounds="[64,193][296,198]"/>
            <node text="Settings" bounds="[64,570][296,594]"/>
          </node>
        </hierarchy>''')
        search = module.ScrollSearch()
        first = search.step(tree)
        self.assertLess(first[1], first[3], 'Start by looking above the current scroll position')
        self.assertLess(first[3]-first[1], 200, 'Do not skip short rows')
        self.assertEqual(search.step(tree), first)
        reverse = search.step(tree)
        self.assertGreater(reverse[1], reverse[3], 'Reverse after a real boundary')
        # Position changes reset the stalled count even when labels are unchanged.
        tree.find('.//node[@text="Settings"]').set('bounds','[64,500][296,524]')
        self.assertEqual(search.step(tree), reverse)
        self.assertEqual(search.stalled, 0)
    def test_browser_menu_search_stops_if_gesture_closes_it(self):
        menu = ET.fromstring(f'''<hierarchy>
          <node package="{module.PACKAGE}" resource-id="{module.PACKAGE}:id/shiva_browser_menu">
            <node package="{module.PACKAGE}" scrollable="true" bounds="[0,193][320,616]"/>
          </node>
        </hierarchy>''')
        page = ET.fromstring(
            '<hierarchy><node text="Downloads" bounds="[10,20][50,80]"/></hierarchy>'
        )
        with (patch.object(module, 'screen', side_effect=(menu, page)),
              patch.object(module, 'swipe') as swipe,
              patch.object(module, 'tap') as tap,
              patch.object(module.time, 'sleep')):
            with self.assertRaisesRegex(AssertionError, 'menu closed'):
                module.scroll_to_label(('Downloads',), in_browser_menu=True)
        swipe.assert_called_once()
        tap.assert_not_called()

    def test_browser_menu_requires_fixed_dialog_identity(self):
        for identifier in (module.PACKAGE + ':id/shiva_browser_menu', 'SHIVA_BROWSER_MENU_FIXED',
                           module.PACKAGE + ':id/SHIVA_BROWSER_MENU_FIXED'):
            tree = ET.fromstring(f'''<hierarchy>
                <node resource-id="{identifier}" package="{module.PACKAGE}">
                    <node package="{module.PACKAGE}" scrollable="true" bounds="[0,180][320,616]"/>
                </node></hierarchy>''')
            self.assertEqual(module.browser_menu(tree).get('resource-id'), identifier)
            tree.find('.//node').set('package', 'other.app')
            self.assertIsNone(module.browser_menu(tree))
        stock = ET.fromstring(f'''<hierarchy>
            <node package="{module.PACKAGE}" resource-id="{module.PACKAGE}:id/design_bottom_sheet">
                <node package="{module.PACKAGE}" content-desc="Close menu"/>
                <node package="{module.PACKAGE}" scrollable="true" bounds="[0,180][320,616]">
                    <node text="Settings" bounds="[64,550][296,574]"/>
                </node>
            </node></hierarchy>''')
        self.assertIsNone(module.browser_menu(stock))
        # Even a close handle and stock labels cannot certify the SHIVA route.
        stock.find('.//node').set('resource-id', '')
        self.assertIsNone(module.browser_menu(stock))
        # A legacy material sheet must not satisfy the fixed-window gate.
        stock.find('.//node').set('resource-id', module.PACKAGE + ':id/design_bottom_sheet')
        ET.SubElement(stock.find('.//node'), 'node',
                      {'package': module.PACKAGE, 'resource-id':'SHIVA_BROWSER_MENU_FIXED'})
        self.assertIsNone(module.browser_menu(stock))

    def test_browser_menu_scroll_probe_requires_motion_both_ways(self):
        def menu(y):
            return ET.fromstring(f'''<hierarchy>
                <node package="{module.PACKAGE}" resource-id="{module.PACKAGE}:id/shiva_browser_menu">
                  <node package="{module.PACKAGE}" scrollable="true" bounds="[0,180][320,616]">
                    <node text="Settings" bounds="[64,{y}][296,{y+24}]"/>
                  </node>
                </node></hierarchy>''')
        with (patch.object(module, 'wait_label'),
              patch.object(module, 'screen', side_effect=(menu(550), menu(400), menu(550), menu(400))),
              patch.object(module, 'swipe') as gesture):
            module.assert_browser_menu_scrolls()
            self.assertEqual(gesture.call_count, 3)
        with (patch.object(module, 'wait_label'),
              patch.object(module, 'screen', side_effect=(menu(550), menu(400), menu(400), menu(400))),
              patch.object(module, 'swipe')):
            with self.assertRaisesRegex(AssertionError, 'both directions'):
                module.assert_browser_menu_scrolls()

    def test_scroller_does_not_swipe_other_app_or_tiny_header(self):
        tree = ET.fromstring(f'''<hierarchy>
          <node package="other" scrollable="true" bounds="[0,0][320,640]"/>
          <node package="{module.PACKAGE}" scrollable="true" bounds="[0,80][320,116]"/>
        </hierarchy>''')
        self.assertIsNone(module.ScrollSearch().step(tree))


if __name__ == '__main__':
    unittest.main()
