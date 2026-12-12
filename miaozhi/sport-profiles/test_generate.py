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
