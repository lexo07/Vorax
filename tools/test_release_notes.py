import unittest

from release_notes import render


class ReleaseNotesTest(unittest.TestCase):
    def test_mixed_sections(self):
        notes = """## Unreleased
- Later work.
## [1.2](https://example.org/v1.2)
### Fixed
- A corner could block the jump.
### Combat
- Added a swipe.
### Sound
- Fixed overlapping calls.
- Added a growl.
## 1.1
- Older work.
"""
        expected = """### Features

- Added a swipe.
- Added a growl.

### Bug Fixes

- A corner could block the jump.
- Fixed overlapping calls.
"""
        self.assertEqual(render(notes, "v1.2"), expected)
        self.assertEqual(render("## 1.2\n" + expected, "1.2"), expected)

    def test_only_populated_sections(self):
        self.assertEqual(render("## 1.0\n- New item.", "1.0"), "### Features\n\n- New item.\n")
        self.assertEqual(render("## 1.0.1\n### Fixes\n- Crashes on load.", "1.0.1"),
                         "### Bug Fixes\n\n- Crashes on load.\n")

    def test_loader_heading_and_indented_text(self):
        changes = "* Added a mold.\n  * Works with iron."
        self.assertEqual(render("# Temper 1.5.0 · Minecraft 1.21.1 · NeoForge\n## Smithing\n" + changes,
                                "1.5.0"), "### Features\n\n" + changes + "\n")

    def test_legacy_dependency_note(self):
        source = "## 1.0\nRequires Diegesis.\n\n### Added\n- Added a mold."
        result = "### Features\n\nRequires Diegesis.\n\n- Added a mold.\n"
        self.assertEqual(render(source, "1.0"), result)
        self.assertEqual(render("## 1.0\n" + result, "1.0"), result)

    def test_incomplete_notes(self):
        for body in ("", "### Fixed\n", "- TODO", "- Bug fixes", "- Item\n## 1.2\n- Duplicate"):
            with self.subTest(body=body), self.assertRaises(ValueError):
                render("## 1.2\n" + body, "1.2")
