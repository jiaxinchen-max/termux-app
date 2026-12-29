#!/usr/bin/env python3
"""Exercise the shared desktop download routing without package/network access."""
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]
ASSETS = ROOT / 'termux-ui/src/main/assets/local-games'


class ComponentPinsTest(unittest.TestCase):
    def test_all_install_groups_use_one_bridge_pin_and_release(self):
        desktop = (ASSETS / 'desktop_install.sh').read_text()
        manifest = (ASSETS / 'x-server-packages.txt').read_text()
        bridge = next(line.split()[1:] for line in manifest.splitlines()
                      if line.startswith('aarch64 termux-render_'))
        server = next(line.split()[1:] for line in manifest.splitlines()
                      if line.startswith('aarch64 xorg-server_'))
        self.assertEqual(len(bridge), 2)
        groups = {}
        for key in ('DEBS', 'LIBXSERVER_DEBS', 'GNOME_RUNTIME_DEBS'):
            group = re.search(r'^' + key + '="(.*?)"', desktop, re.M | re.S)[1]
            groups[key] = group
            self.assertEqual([line.split() for line in group.splitlines()
                              if line.startswith('termux-render_')], [bridge])
        self.assertIn(' '.join(server), groups['LIBXSERVER_DEBS'])
        tag = re.search(r'^LIBXSERVER_RELEASE_TAG="(.*?)"', desktop, re.M)[1]
        self.assertIn('/' + tag + '"', (ROOT / 'termux-ui/src/main/java/com/termux/ui/api/XServerTasks.java').read_text())
        # Execute the actual routing function: KWin and GNOME use other release
        # hosts for their own payloads, but must fetch the bridge from libxserver.
        function = re.search(r'^host_manifest_group\(\) \{.*?^\}', desktop, re.M | re.S)[0]
        with tempfile.TemporaryDirectory() as directory:
            script = Path(directory) / 'routing.sh'
            script.write_text('set -eu\nLIBXSERVER_RELEASE_TAG=' + tag + '\n'
                'LIBXSERVER_BASE_URL=https://github.com/jiaxinchen-max/xserver/releases/download/' + tag + '\n'
                + function + '\nhost_manifest_group "$1" other-tag https://example.invalid/other\n')
            lines = subprocess.check_output(['sh', str(script), '\n'.join([
                ' '.join(bridge), 'kwin_6.7.5-5_aarch64.deb aabb'])], text=True).splitlines()
        self.assertEqual(lines[0].split()[2:], [tag,
            'https://github.com/jiaxinchen-max/xserver/releases/download/' + tag])
        self.assertEqual(lines[1].split()[2:], ['other-tag', 'https://example.invalid/other'])


if __name__ == '__main__':
    unittest.main()
