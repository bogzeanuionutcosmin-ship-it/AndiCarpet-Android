import importlib.util
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location('fenix_test', Path(__file__).with_name('android-test.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class UI(unittest.TestCase):
    def test_production_package_requires_explicit_signed_upgrade_on_emulator(self):
        env = {'SHIVA_FENIX_PROBE_PACKAGE': 'org.shiva.video', 'ANDROID_SERIAL': 'emulator-5554'}
        with patch.dict(module.os.environ, env, clear=True):
            with self.assertRaises(ValueError):
                runpy.run_path(spec.origin)
            module.os.environ['SHIVA_FENIX_SIGNED_UPGRADE'] = 'true'
            self.assertTrue(runpy.run_path(spec.origin)['SIGNED_UPGRADE'])
            module.os.environ['ANDROID_SERIAL'] = 'physical-device'
            with self.assertRaises(ValueError):
                runpy.run_path(spec.origin)

    def test_failed_window_dump_does_not_read_old_hierarchy(self):
        with patch.object(module, 'adb', side_effect=('', 'ERROR: could not get idle state.')) as adb:
            with self.assertRaisesRegex(module.subprocess.SubprocessError, 'could not get idle state'):
                module.screen()
        path = '/sdcard/shiva-fixture-ui.xml'
        self.assertEqual([entry.args for entry in adb.call_args_list], [
            ('shell', 'rm', '-f', path),
            ('shell', f'uiautomator dump {path} 2>&1'),
        ])

    def test_navigation_logs_intent_status_without_retry(self):
        with patch.object(module, 'adb', return_value='Status: ok\nWarning: Activity not started, intent delivered to existing task\nTotalTime: 0') as adb:
            with patch('builtins.print') as report:
                module.navigate('/watch')
            adb.assert_called_once_with('shell', 'am', 'start', '-W', '-a', 'android.intent.action.VIEW',
                                        '-d', module.BASE + '/watch', '-p', module.PACKAGE)
            self.assertIn('Status: ok', report.call_args.args[0])
            self.assertIn('intent delivered to existing task', report.call_args.args[0])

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

    def gallery_fixture(self):
        return ET.fromstring(f'''<hierarchy>
            <node package="{module.PACKAGE}" content-desc="Opțiuni galerie" bounds="[270,35][312,77]"/>
            <node package="{module.PACKAGE}" class="android.widget.GridView" bounds="[8,139][312,608]">
              <node package="{module.PACKAGE}" class="android.widget.LinearLayout" bounds="[8,139][156,319]">
                <node package="{module.PACKAGE}" class="android.widget.FrameLayout" bounds="[13,144][151,266]">
                  <node package="{module.PACKAGE}" class="android.widget.ImageView" bounds="[13,144][151,266]"/>
                </node>
                <node package="{module.PACKAGE}" text="shiva-export-source.mp4" class="android.widget.TextView" bounds="[13,266][151,299]"/>
                <node package="{module.PACKAGE}" text="0:02 · 960×540 · 0.6 MB" bounds="[13,299][151,314]"/>
              </node>
              <node package="{module.PACKAGE}" class="android.widget.LinearLayout" bounds="[163,139][311,320]">
                <node package="{module.PACKAGE}" class="android.widget.FrameLayout" bounds="[168,144][306,266]">
                  <node package="{module.PACKAGE}" class="android.widget.ImageView" bounds="[168,144][306,266]"/>
                </node>
                <node package="{module.PACKAGE}" text="★ SHIVA-local-fixture.png" bounds="[168,266][306,300]"/>
              </node>
            </node>
        </hierarchy>''')

    def test_gallery_matches_exact_owned_card_thumbnail_not_title_or_sibling(self):
        tree = self.gallery_fixture()
        grid = module.gallery_grid(tree)
        self.assertIsNotNone(grid)
        self.assertEqual(module.gallery_preview_point(grid, ('shiva-export-source.mp4',)), (82,205))
        self.assertEqual(module.gallery_preview_point(grid, ('★ SHIVA-local-fixture.png',)), (237,205))
        self.assertIsNone(module.gallery_preview_point(grid, ('export-source.mp4',)))
        previews = list(grid.iter('node'))
        image = next(n for n in previews if n.get('class') == 'android.widget.ImageView')
        image.set('bounds', '[13,0][151,130]')
        self.assertIsNone(module.gallery_preview_point(grid, ('shiva-export-source.mp4',)))
        tree.find('.//node[@content-desc="Opțiuni galerie"]').set('package', 'fake.app')
        self.assertIsNone(module.gallery_grid(tree))

    def test_gallery_duplicate_card_names_are_rejected(self):
        tree = self.gallery_fixture()
        grid = module.gallery_grid(tree)
        grid.find('.//node[@text="★ SHIVA-local-fixture.png"]').set('text', 'shiva-export-source.mp4')
        self.assertIsNone(module.gallery_preview_point(grid, ('shiva-export-source.mp4',)))

    def test_gallery_requires_actual_player_and_bounded_second_tap(self):
        with patch.object(module, 'PACKAGE', 'org.shiva.video.browserpreview'):
            gallery = self.gallery_fixture()
            player = ET.fromstring(f'''<hierarchy>
                <node package="{module.PACKAGE}" text="shiva-export-source.mp4" bounds="[50,35][220,77]"/>
                <node package="{module.PACKAGE}" text="Editează" bounds="[110,470][210,510]"/>
            </hierarchy>''')
            with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
                  patch.object(module, 'screen', side_effect=(gallery,gallery,player)),
                  patch.object(module, 'tap') as tap,
                  patch.object(module.time, 'sleep')):
                module.open_visible_gallery_card(('shiva-export-source.mp4',), (82,205))
                tap.assert_called_once_with((82,205))
            with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
                  patch.object(module, 'screen', side_effect=(gallery,gallery,gallery,gallery,gallery,player)),
                  patch.object(module, 'tap') as tap,
                  patch.object(module.time, 'sleep')):
                module.open_visible_gallery_card(('shiva-export-source.mp4',), (82,205))
                self.assertEqual(tap.call_count, 2)
                self.assertEqual(tap.call_args_list[0], tap.call_args_list[1])

    def test_gallery_wrong_screen_never_gets_tapped_or_certified(self):
        with patch.object(module, 'PACKAGE', 'org.shiva.video.browserpreview'):
            gallery = self.gallery_fixture()
            wrong = ET.fromstring(f'<hierarchy><node package="{module.PACKAGE}" text="shiva-export-source.mp4" bounds="[0,0][100,100]"/></hierarchy>')
            with (patch.dict(module.os.environ, {'ANDROID_SERIAL': 'emulator-5554'}),
                  patch.object(module, 'screen', side_effect=(gallery,gallery,wrong,wrong,wrong)),
                  patch.object(module, 'tap') as tap,
                  patch.object(module.time, 'sleep'),
                  patch.object(module.time, 'monotonic', side_effect=range(6)),
                  patch.object(module, 'gallery_open_diagnostics') as diag):
                with self.assertRaisesRegex(AssertionError, 'did not open'):
                    module.open_visible_gallery_card(('shiva-export-source.mp4',), (82,205), timeout=5)
                tap.assert_called_once_with((82,205))
                diag.assert_called_once()


if __name__ == '__main__':
    unittest.main()
