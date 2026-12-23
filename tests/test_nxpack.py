#!/usr/bin/env python3
"""nxpack tests: round-trip, tamper, manifest and forbidden-ref checks.

Run: python3 -m unittest discover -s tests -v   (from ModuleKit root)
Uses 2048-bit keys for speed; nxpack defaults to 3072 like the
official modules.
"""
import importlib.util
import json
import os
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NXPACK = os.path.join(ROOT, "nxpack")
spec = importlib.util.spec_from_loader("nxpack", loader=None)
nx = importlib.util.module_from_spec(spec)
exec(compile(open(NXPACK).read(), NXPACK, "exec"), nx.__dict__)


def fake_dex(extra=b""):
    # Minimal header satisfying nxpack/host magic, size and Adler-32
    # checks, with embedded strings for the forbidden-reference scan.
    body = bytearray(b"dex\n035\x00" + b"\x00" * 104 + extra)
    struct.pack_into("<I", body, 32, len(body))
    struct.pack_into("<I", body, 8, zlib.adler32(bytes(body[12:])) & 0xFFFFFFFF)
    return bytes(body)


def png(w, h):
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + ihdr
            + b"\x00" * 4 + struct.pack(">I", 0) + b"IEND" + b"\xaeB`\x82")


JPEG = b"\xff\xd8\xff\xe0fake\xff\xd9"


MANIFEST = {
    "id": "com.example.hello", "name": "Hello", "version": "1.0.0",
    "versionCode": 1, "contract": 1, "author": "Example",
    "entry": "com.example.hello.HelloModule",
    "description": "test", "accent": "#112233",
    "permissions": ["private-storage"], "slots": ["screen"],
}


def make_pkg(dirpath, manifest=None, dex=None, extra=None):
    os.makedirs(dirpath, exist_ok=True)
    with open(os.path.join(dirpath, "manifest.json"), "w") as f:
        json.dump(manifest or MANIFEST, f)
    with open(os.path.join(dirpath, "classes.dex"), "wb") as f:
        f.write(dex if dex is not None else fake_dex(
            b"Lcom/example/hello/HelloModule;"
            b"Lneel/nex/player/modules/host/NexModule;"
            b"Lneel/nex/player/modules/host/ModuleHost$Palette;"))
    for name, data in (extra or {}).items():
        full = os.path.join(dirpath, name)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "wb") as f:
            f.write(data)
    return dirpath


class NxpackTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="nxpack-test-")
        cls.key = nx.generate_key(2048)
        n, e, d, p, q = cls.key
        cls.priv = os.path.join(cls.tmp, "author-private.pem")
        with open(cls.priv, "w") as f:
            f.write(nx.pkcs8_pem(n, e, d, p, q))

    def run_cli(self, *argv):
        return subprocess.run([sys.executable, NXPACK, *argv],
                              capture_output=True, text=True, cwd=self.tmp)

    def sign(self, pkg, out="hello-1.0.0.nx"):
        r = self.run_cli("sign", pkg, "--key", self.priv,
                         "--out", os.path.join(self.tmp, out))
        self.assertEqual(r.returncode, 0, r.stderr)
        return os.path.join(self.tmp, out)

    def test_sign_validate_inspect_roundtrip(self):
        pkg = make_pkg(os.path.join(self.tmp, "pkg1"),
                       extra={"icon.png": png(64, 64),
                              "assets/wallpaper.jpg": JPEG})
        nxfile = self.sign(pkg)
        r = self.run_cli("validate", nxfile)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("OK com.example.hello 1.0.0", r.stdout)
        r = self.run_cli("inspect", nxfile)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("fingerprint:", r.stdout)
        self.assertIn("assets/wallpaper.jpg", r.stdout)
        self.assertIn("signature: valid", r.stdout)

    def test_tamper_fails(self):
        pkg = make_pkg(os.path.join(self.tmp, "pkg2"))
        nxfile = self.sign(pkg, "tamper.nx")
        with zipfile.ZipFile(nxfile) as z:
            entries = {n: z.read(n) for n in z.namelist()}
        for victim in ("manifest.json", "classes.dex"):
            bad = dict(entries)
            data = bytearray(bad[victim])
            data[-1] ^= 0x01
            bad[victim] = bytes(data)
            path = os.path.join(self.tmp, "bad-%s.nx" % victim)
            with zipfile.ZipFile(path, "w") as z:
                for n, d in bad.items():
                    z.writestr(n, d)
            r = self.run_cli("validate", path)
            self.assertEqual(r.returncode, 1, victim)
            self.assertIn("tampered", r.stderr)

    def test_manifest_rejections(self):
        cases = [
            ({"contract": 2}, "contract"),
            ({"versionCode": 0}, "versionCode"),
            ({"id": "Bad Id!"}, "id"),
            ({"entry": "neel.nex.player.MainActivity"}, "entry"),
            ({"permissions": ["root"]}, "permissions"),
            ({"slots": ["player"]}, "slots"),
            ({"author": ""}, "author"),
            ({"accent": "red"}, "accent"),
        ]
        for patch, field in cases:
            m = dict(MANIFEST, **patch)
            with self.assertRaises(nx.Fail, msg=field) as cm:
                nx.validate_manifest(m)
            self.assertIn(field, str(cm.exception))

    def test_forbidden_dex_and_source(self):
        pkg = make_pkg(os.path.join(self.tmp, "pkg3"),
                       dex=fake_dex(b"Lneel/nex/player/ModuleLoader;"))
        r = self.run_cli("validate", pkg)
        self.assertEqual(r.returncode, 1)
        self.assertIn("ModuleLoader", r.stderr)

        src = os.path.join(self.tmp, "src1")
        os.makedirs(os.path.join(src, "com/example/hello"))
        with open(os.path.join(src, "manifest.json"), "w") as f:
            json.dump(MANIFEST, f)
        with open(os.path.join(src, "com/example/hello/HelloModule.java"), "w") as f:
            f.write("package com.example.hello;\n"
                    "import neel.nex.player.modules.host.NexModule;\n"
                    "import org.videolan.libvlc.LibVLC;\n")
        r = self.run_cli("validate", src)
        self.assertEqual(r.returncode, 1)
        self.assertIn("org.videolan", r.stderr)

    def test_keygen_and_generate_key_sign(self):
        pkg = make_pkg(os.path.join(self.tmp, "pkg4"))
        r = self.run_cli("sign", pkg, "--generate-key",
                         os.path.join(self.tmp, "gen"), "--bits", "2048",
                         "--out", os.path.join(self.tmp, "gen.nx"))
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertTrue(os.path.exists(os.path.join(self.tmp, "gen-private.pem")))
        r = self.run_cli("validate", os.path.join(self.tmp, "gen.nx"))
        self.assertEqual(r.returncode, 0, r.stderr)
        # Refuse to clobber an existing author key.
        r = self.run_cli("keygen", "--bits", "2048", "--out-prefix",
                         os.path.join(self.tmp, "gen"))
        self.assertEqual(r.returncode, 1)

    def test_size_and_entry_limits(self):
        pkg = make_pkg(os.path.join(self.tmp, "pkg5"),
                       extra={"icon.png": png(2048, 64)})
        r = self.run_cli("validate", pkg)
        self.assertEqual(r.returncode, 1)
        self.assertIn("icon.png", r.stderr)
        entries = {"manifest.json": json.dumps(MANIFEST).encode(),
                   "classes.dex": fake_dex(), "evil.sh": b"x"}
        with self.assertRaises(nx.Fail):
            nx.validate_entries(entries, require_signed=False)

    # ---- entry boundaries and signature v2 (VAPT, Dec 2026) ----

    def entries_of(self, path):
        with zipfile.ZipFile(path) as z:
            return {n: z.read(n) for n in z.namelist()}

    def write_nx(self, name, entries):
        path = os.path.join(self.tmp, name)
        with zipfile.ZipFile(path, "w") as z:
            for n, d in entries.items():
                z.writestr(n, d)
        return path

    def art_pkg(self, name, manifest=None):
        return make_pkg(os.path.join(self.tmp, name), manifest=manifest,
                        extra={"icon.png": png(64, 64),
                               "banner.png": png(128, 64),
                               "assets/a.png": png(8, 8),
                               "assets/b.png": png(16, 16)})

    def test_v1_shifted_boundary_refused(self):
        e = self.entries_of(self.sign(self.art_pkg("pkg6"), "shift.nx"))
        # Same signed byte stream, split differently: the icon's
        # bytes moved into the banner entry.
        bad = dict(e)
        bad["banner.png"] = bad.pop("icon.png") + e["banner.png"]
        r = self.run_cli("validate", self.write_nx("shift-bad.nx", bad))
        self.assertEqual(r.returncode, 1)
        self.assertIn("banner.png", r.stderr)

    def test_v2_roundtrip_and_rename_refused(self):
        pkg = self.art_pkg("pkg7")
        out = os.path.join(self.tmp, "v2.nx")
        r = self.run_cli("sign", pkg, "--key", self.priv, "--out", out, "--v2")
        self.assertEqual(r.returncode, 0, r.stderr)
        e = self.entries_of(out)
        self.assertIn("signature-v2.bin", e)
        self.assertIn("signature.bin", e)  # older hosts
        r = self.run_cli("inspect", out)
        self.assertEqual(r.returncode, 0, r.stderr)
        # Renaming keeps the v1 byte stream but breaks v2.
        bad = dict(e)
        bad["assets/c.png"] = bad.pop("assets/b.png")
        r = self.run_cli("validate", self.write_nx("v2-renamed.nx", bad))
        self.assertEqual(r.returncode, 1)
        self.assertIn("tampered", r.stderr)

    def test_signing_2_requires_v2(self):
        pkg = self.art_pkg("pkg8", manifest=dict(MANIFEST, signing=2))
        out = self.sign(pkg, "req.nx")  # signing:2 adds v2 without --v2
        e = self.entries_of(out)
        self.assertIn("signature-v2.bin", e)
        del e["signature-v2.bin"]
        r = self.run_cli("validate", self.write_nx("req-stripped.nx", e))
        self.assertEqual(r.returncode, 1)
        self.assertIn("signature v2", r.stderr)
        with self.assertRaises(nx.Fail):
            nx.validate_manifest(dict(MANIFEST, signing=3))

    def test_example_packages_still_valid(self):
        examples = os.path.join(ROOT, "examples")
        for f in sorted(os.listdir(examples)):
            if f.endswith(".nx"):
                r = self.run_cli("validate", os.path.join(examples, f))
                self.assertEqual(r.returncode, 0, f + ": " + r.stderr)


    # ---- NexPlayer 5.1 (host versionCode 77) contract additions ----
    FEATURES = [{"id": "brightness", "name": "Brightness swipe", "default": True},
                {"id": "lock", "name": "Lock button"}]

    def test_51_fields_accepted(self):
        m = dict(MANIFEST, minHost=77, features=self.FEATURES,
                 permissions=["player-controls", "player-events", "listing"],
                 slots=["player-controls", "listing", "settings"])
        self.assertEqual(nx.validate_manifest(m), [])

    def test_51_manifest_rejections(self):
        too_many = [{"id": "f%d" % i, "name": "F%d" % i} for i in range(17)]
        cases = [
            ({"features": self.FEATURES}, "minHost"),            # features need 5.1
            ({"minHost": 0}, "minHost"),
            ({"minHost": "77"}, "minHost"),
            ({"minHost": 77, "features": [{"id": "Bad Id", "name": "x"}]}, "features"),
            ({"minHost": 77, "features": [{"id": "a", "name": "x"}, {"id": "a", "name": "y"}]}, "features"),
            ({"minHost": 77, "features": [{"id": "a"}]}, "features"),
            ({"minHost": 77, "features": [{"id": "a", "name": "x", "default": "yes"}]}, "features"),
            ({"minHost": 77, "features": too_many}, "features"),
            ({"minHost": 77, "features": "brightness"}, "features"),
        ]
        for patch, field in cases:
            m = dict(MANIFEST, **patch)
            with self.assertRaises(nx.Fail, msg=repr(patch)) as cm:
                nx.validate_manifest(m)
            self.assertIn(field, str(cm.exception))

    def test_51_contract_types_need_min_host(self):
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/NexModulePlayerControls;")
        old = make_pkg(os.path.join(self.tmp, "p51a"), dex=dex)
        r = self.run_cli("validate", old)
        self.assertEqual(r.returncode, 1)
        self.assertIn("minHost", r.stderr)
        ok = make_pkg(os.path.join(self.tmp, "p51b"), manifest=dict(MANIFEST, minHost=77), dex=dex)
        r = self.run_cli("validate", ok)
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_51_track_actions_type_allowed_with_min_host(self):
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/NexModuleTrackActions;"
                       b"Lneel/nex/player/modules/host/NexModuleTrackActions$TrackAction;")
        r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p51t"), dex=dex))
        self.assertEqual(r.returncode, 1)
        self.assertIn("minHost", r.stderr)
        ok = make_pkg(os.path.join(self.tmp, "p51u"), manifest=dict(MANIFEST, minHost=77), dex=dex)
        r = self.run_cli("validate", ok)
        self.assertEqual(r.returncode, 0, r.stderr)

    # ---- NexPlayer 5.2 (host versionCode 78) contract additions ----
    def test_52_permissions_known(self):
        m = dict(MANIFEST, minHost=78, permissions=["item-actions", "media-info"])
        self.assertEqual(nx.validate_manifest(m), [])

    def test_52_item_actions_type_needs_min_host_78(self):
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/NexModuleItemActions;"
                       b"Lneel/nex/player/modules/host/NexModuleItemActions$ItemAction;")
        for mh, code in ((0, 1), (77, 1), (78, 0)):
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p52i%d" % mh),
                             manifest=dict(MANIFEST, minHost=mh) if mh else MANIFEST, dex=dex))
            self.assertEqual(r.returncode, code, (mh, r.stderr))
            if code:
                self.assertIn("minHost", r.stderr)
                self.assertIn("78", r.stderr)

    def test_media_info_hook_needs_host_52(self):
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/NexModuleMediaInfo;")
        for mh, code in ((77, 1), (78, 0)):
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p52m%d" % mh),
                             manifest=dict(MANIFEST, minHost=mh), dex=dex))
            self.assertEqual(r.returncode, code, (mh, r.stderr))
            if code:
                self.assertIn("78", r.stderr)

    def test_lan_media_permission_known(self):
        r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "plan"),
                         manifest=dict(MANIFEST, minHost=79, permissions=["lan-media"])))
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_network_source_hook_needs_host_53(self):
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/NexModuleNetworkSource;")
        for mh, code in ((78, 1), (79, 0)):
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p53n%d" % mh),
                             manifest=dict(MANIFEST, minHost=mh), dex=dex))
            self.assertEqual(r.returncode, code, (mh, r.stderr))
            if code:
                self.assertIn("79", r.stderr)

    def test_53_lan_calls_need_min_host_79(self):
        for name in (b"\x11lanStartDiscovery\x00", b"\x07lanList\x00", b"\x12refreshNetworkRows\x00"):
            dex = fake_dex(b"Lcom/example/hello/HelloModule;" + name)
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p53c%d" % len(name)),
                             manifest=dict(MANIFEST, minHost=78), dex=dex))
            self.assertEqual(r.returncode, 1, (name, r.stderr))
            self.assertIn("79", r.stderr)

    def test_52_host_calls_and_types_need_min_host_78(self):
        items = (b"\x10readMediaDetails\x00", b"\x12playerMediaDetails\x00",
                 b"\x0eplayerNotifyAt\x00", b"\x0bplayerPause\x00", b"\x0aplayerPlay\x00",
                 b"\x0fplayerIsPlaying\x00", b"\x0fplayerStepFrame\x00",
                 b"Lneel/nex/player/modules/host/ModuleHost$MediaDetails;",
                 b"Lneel/nex/player/modules/host/ModuleHost$Track;",
                 b"Lneel/nex/player/modules/host/ModuleHost$DetailsCallback;",
                 b"Lneel/nex/player/modules/host/ModuleHost$PositionAlarm;")
        for i, item in enumerate(items):
            dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                           b"Lneel/nex/player/modules/host/NexModule;" + item)
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p52c%d" % i),
                             manifest=dict(MANIFEST, minHost=77), dex=dex))
            self.assertEqual(r.returncode, 1, item)
            self.assertIn("78", r.stderr)
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p52d%d" % i),
                             manifest=dict(MANIFEST, minHost=78), dex=dex))
            self.assertEqual(r.returncode, 0, (item, r.stderr))

    def test_51_host_calls_need_min_host(self):
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/NexModule;"
                       b"\x0eplayerSetBrightness\x00")
        r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "p51c"), dex=dex))
        self.assertEqual(r.returncode, 1)
        self.assertIn("minHost", r.stderr)

    def test_51_app_update_permission_and_methods(self):
        m = dict(MANIFEST, minHost=77, permissions=["app-update"])
        self.assertEqual(nx.validate_manifest(m), [])
        for name in (b"\x0cinstallAppUpdate\x00", b"\x0csetAttention\x00"):
            dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                           b"Lneel/nex/player/modules/host/NexModule;" + name)
            r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "pau%d" % len(name)), dex=dex))
            self.assertEqual(r.returncode, 1, name)
            self.assertIn("minHost", r.stderr)
        dex = fake_dex(b"Lcom/example/hello/HelloModule;"
                       b"Lneel/nex/player/modules/host/ModuleHost$AppEvents;")
        r = self.run_cli("validate", make_pkg(os.path.join(self.tmp, "pae"), dex=dex))
        self.assertEqual(r.returncode, 1)
        self.assertIn("minHost", r.stderr)
        ok = make_pkg(os.path.join(self.tmp, "pae77"),
                      manifest=dict(MANIFEST, minHost=77, permissions=["app-update"]), dex=dex)
        r = self.run_cli("validate", ok)
        self.assertEqual(r.returncode, 0, r.stderr)

if __name__ == "__main__":
    unittest.main()
