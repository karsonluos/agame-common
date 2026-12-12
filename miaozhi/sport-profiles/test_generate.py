import json
import unittest

from generate import HOSTS, ROOT, render


class ProfileTest(unittest.TestCase):
    def test_configs_and_visual_order(self):
        for product, (_, _, native) in HOSTS.items():
            cfg = json.loads((ROOT / (product + '.json')).read_text())
            for source in render(product, cfg):
                self.assertIn('sportStartTab', source)
            reordered = dict(cfg, tabs=native[::-1], start=native[-1])
            kt, ark = render(product, reordered)
            self.assertIn('tabs = listOf(' + json.dumps(native[::-1])[1:-1], kt)
            self.assertIn(json.dumps(native[::-1]), ark)
            self.assertIn('SportNavigation(sportProfile, ' + json.dumps(native), ark)

    def test_tab_bar_metrics(self):
        for product in HOSTS:
            cfg = json.loads((ROOT / (product + '.json')).read_text())
            for platform, output in zip(['android', 'harmony'], render(product, cfg)):
                metrics = cfg['tabBar'][platform]
                for key in ('iconSize', 'labelSize', 'gap'):
                    name = 'sportTab' + key[0].upper() + key[1:]
                    self.assertRegex(output, name + r'(?:: number)? = ' + str(metrics[key]) + r'\b')
                for invalid in [dict(iconSize=0), dict(labelSize=True), dict(gap=-1), dict(gap=3.5),
                                dict(missing=0), dict(iconSize=61), dict(labelSize=65), dict(gap=100)]:
                    with self.assertRaises(ValueError):
                        bar = dict(cfg['tabBar'])
                        bar[platform] = dict(metrics, **invalid)
                        render(product, dict(cfg, tabBar=bar))
            with self.assertRaises(ValueError):
                render(product, dict(cfg, tabBar={}))
            with self.assertRaises(ValueError):
                render(product, dict(cfg, schema=3))

    def test_fixed_label_line(self):
        cfg = json.loads((ROOT / 'mytracks.json').read_text())
        cfg['tabBar']['harmony']['labelSize'] = 15
        with self.assertRaises(ValueError):
            render('mytracks', cfg)

    def test_cursor_contract(self):
        for product in HOSTS:
            cfg = json.loads((ROOT / (product + '.json')).read_text())
            for source in render(product, cfg):
                self.assertIn('DistanceReportMode.' + cfg['distanceReport'], source)
            if product != 'steptoday':
                with self.assertRaises(ValueError):
                    render(product, dict(cfg, distanceReport='MILESTONE_INDEX'))
                for source in render(product, dict(cfg, distanceReport='INTERVAL_BOUNDARY')):
                    self.assertIn('DistanceReportMode.INTERVAL_BOUNDARY', source)

    def test_recording_and_export_options(self):
        cfg = json.loads((ROOT / 'speedometer.json').read_text())
        for override in [dict(extendedGpx=1), dict(overspeedCooldownMs=-1), dict(overspeedCooldownMs=True)]:
            with self.assertRaises(ValueError):
                render('speedometer', dict(cfg, **override))
        for source in render('speedometer', dict(cfg, extendedGpx=False, overspeedCooldownMs=0)):
            self.assertIn('false', source)
            self.assertIn('overspeedCooldownMs', source)
        cfg = json.loads((ROOT / 'mytracks.json').read_text())
        with self.assertRaises(ValueError):
            render('mytracks', dict(cfg, countPlannedRoutes='true'))

    def test_menus_are_typed_and_keep_group_order(self):
        for product in HOSTS:
            cfg = json.loads((ROOT / (product + '.json')).read_text())
            for name, groups in cfg['menus'].items():
                reversed_ids = [action for group in groups for action in group][::-1]
                for candidate in [[reversed_ids], [[reversed_ids[0]]], [[x] for x in reversed_ids]]:
                    menus = dict(cfg['menus'], **{name: candidate})
                    kt, ark = render(product, dict(cfg, menus=menus))
                    self.assertIn(f'{name}Menu: SportMenu = new SportMenu({json.dumps(candidate)});', ark)
                    args = ', '.join('listOf(' + json.dumps(g)[1:-1] + ')' for g in candidate)
                    self.assertIn(f'{name}Menu = SportMenu(listOf({args}))', kt)

    def test_unknown_duplicate_and_malformed_menu_actions(self):
        for product in HOSTS:
            cfg = json.loads((ROOT / (product + '.json')).read_text())
            menus = cfg['menus']
            for name, groups in menus.items():
                action = groups[0][0]
                for bad in [None, [], [action], [[]], [[action], []], [[action], [action]],
                            [[action, action]], [[1]], [[{}]], [['unknown']], [['stop']], [['']]]:
                    with self.subTest(menu=name, bad=bad), self.assertRaises(ValueError):
                        render(product, dict(cfg, menus=dict(menus, **{name: bad})))
            for invalid in [dict(menus={}), dict(menus=dict(menus, unknown=[['a']])), dict(schema=4)]:
                with self.assertRaises(ValueError):
                    render(product, dict(cfg, **invalid))

    def test_invalid_inputs(self):
        cfg = json.loads((ROOT / 'steptoday.json').read_text())
        for override in [
            dict(schema=1), dict(distanceReport='CURRENT_DISTANCE'), dict(tabs=['home'] * 4), dict(start='removed'),
            dict(tabs=['home', 1]), dict(freeTrackLimit=-1), dict(freeTrackLimit=True),
            dict(altitudeAccess='HOST'), dict(unknown=True), dict(quotas={}),
            dict(quotas=dict(cfg['quotas'], freeThemes=-1)),
        ]:
            with self.subTest(override=override), self.assertRaises(ValueError):
                render('steptoday', dict(cfg, **override))


if __name__ == '__main__':
    unittest.main()
