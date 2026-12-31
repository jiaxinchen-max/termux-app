"""Run the actual Native and PRoot launcher assembly blocks with a frozen game setting."""
from pathlib import Path
import shlex
import subprocess
import unittest


ASSETS = Path(__file__).resolve().parents[2] / "main/assets/local-games"


class WineDllOverridesTest(unittest.TestCase):
    def run_launcher(self, translator, custom, native=False):
        base = "d3d11,dxgi=n;ddraw,wined3d=b"
        setup = f'''
            . {shlex.quote(str(ASSETS / "controller_runtime.sh"))}
            GAMES_RUNTIME_SCRIPT_DIR={shlex.quote(str(ASSETS))}
            NATIVE_D3D_OVERRIDES={shlex.quote(base)}
            WINEDLLOVERRIDES={shlex.quote(base)}
            GAMES_CUSTOM_DLL_OVERRIDES="$1"
            RUNTIME_TRANSLATOR="$2"
            terminal_failure() {{ printf '%s\n' "$1" >&2; exit 7; }}
        '''
        if native:
            launcher = ASSETS / "start_termux_box_game.sh"
            block = launcher.read_text().split("# Apply both input library settings", 1)[1]
            block = block.split("# Mount the imported root", 1)[0]
        else:
            launcher = ASSETS / "start_rootfs_game.sh"
            block = launcher.read_text().split("# Apply both input library settings", 1)[1]
            block = block.split('[ ! -e "$CANCEL_PATH" ]', 1)[0]
        setup += f'SCRIPT_PATH={shlex.quote(str(launcher))}\n'
        return subprocess.run(
            ["sh", "-c", setup + "#" + block + '\nprintenv WINEDLLOVERRIDES',
             "probe", custom, translator],
            text=True, capture_output=True, timeout=10,
        )

    def test_custom_rules_replace_only_the_named_members_on_all_backends(self):
        for translator, native in (("box64", True), ("box64", False), ("hangover", False)):
            with self.subTest(translator=translator, native=native):
                result = self.run_launcher(translator, "dxgi=builtin;dinput8=builtin;winhttp=native,builtin", native)
                self.assertEqual(0, result.returncode, result.stderr)
                entries = result.stdout.strip().split(";")
                self.assertIn("d3d11=n", entries)
                self.assertIn("ddraw,wined3d=b", entries)
                self.assertIn("dinput=native,builtin", entries)
                self.assertEqual(["dxgi=builtin"], [rule for rule in entries if "dxgi" in rule])
                self.assertEqual(["dinput8=builtin"], [rule for rule in entries if "dinput8" in rule])
                self.assertIn("winhttp=native,builtin", entries)

    def test_no_custom_rules_preserves_the_original_rules(self):
        for native in (True, False):
            with self.subTest(native=native):
                result = self.run_launcher("box64", "", native)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertTrue(result.stdout.startswith("d3d11,dxgi=n;ddraw,wined3d=b;"))
                self.assertIn("dinput8=native,builtin;", result.stdout)

    def test_invalid_rules_stop_launch(self):
        for custom in ("../winhttp=native", "winhttp=invalid", "winhttp=builtin;winhttp=native",
                       "winhttp=builtin\nfoo=native", "xinput1_3=native"):
            with self.subTest(custom=custom):
                result = self.run_launcher("hangover", custom)
                self.assertNotEqual(0, result.returncode)
                self.assertIn("custom_dll_overrides_invalid", result.stderr)
                self.assertEqual("", result.stdout)
        result = self.run_launcher("box64", "dinput8=native", native=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("dinput8=native\n", result.stdout)


if __name__ == "__main__":
    unittest.main()
