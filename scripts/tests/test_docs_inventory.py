"""Contract tests for scripts/docs_inventory.py (C-404), over trees built in a temporary directory."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import docs_inventory  # noqa: E402

CONFIG = """export default defineConfig({ integrations: [starlight({ title: 'x', social: [{ label: 'a', href: 'https://x' }],
  sidebar: [
    { label: 'Home', link: '/' },
    { label: 'Start', items: ['start/library', 'start/plugin'] },
    { label: 'Troubleshooting', items: ['troubleshooting', 'troubleshooting/find'] },
  ] })] });
"""
RES = """| Path | Words | doc_type | Type source | doc_tier | Serves |
|---|---|---|---|---|---|
| docs/index.md | 0 | landing | nav | first-steps | UC-01 |
| docs/start/library.md | 0 | how-to | nav | first-steps | UC-01 |
| docs/start/plugin.md | 0 | how-to | nav | first-steps | UC-02 |
| docs/troubleshooting/index.md | 0 | troubleshooting | read | none | UC-13 |
| docs/troubleshooting/find.md | 0 | troubleshooting | read | none | UC-13 |
"""
PAGES = {
    "index.md": "<!-- doc_type: landing -->\n<!-- doc_tier: first-steps -->\n\n# Home\n\nGoal.\n",
    "start/library.mdx": "{/* doc_type: how-to */}\n{/* doc_tier: first-steps */}\n\n# Lib {#lib}\n\nGoal.\n",
    "start/plugin.md": "<!-- doc_type: how-to -->\n<!-- doc_tier: first-steps -->\n\n# Plug\n\nGoal.\n",
    "troubleshooting/index.md": "<!-- doc_type: troubleshooting -->\n\n# Errors\n\nGoal.\n",
    "troubleshooting/find.md": "<!-- doc_type: troubleshooting -->\n\n# Find\n\nGoal.\n",
}


class Tree:
    def __init__(self, pages=None, config=CONFIG, res=RES):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "site").mkdir()
        (self.root / "docs").mkdir()
        (self.root / "site" / "astro.config.mjs").write_text(config, encoding="utf-8")
        (self.root / "res.md").write_text(res, encoding="utf-8")
        for rel, text in (PAGES if pages is None else pages).items():
            p = self.root / "docs" / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(text, encoding="utf-8")

    def run(self):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = docs_inventory.main(["check", "--root", str(self.root), "--res", str(self.root / "res.md")])
        return code, out.getvalue()


class Inventory(unittest.TestCase):
    def test_a_passing_tree_exits_0_and_mdx_normalises_to_its_slug(self):
        code, out = Tree().run()
        self.assertEqual((code, out), (0, ""))

    def test_a_missing_page_is_named_with_the_sidebar_entry_and_the_table_row(self):
        pages = {k: v for k, v in PAGES.items() if k != "start/plugin.md"}
        code, out = Tree(pages).run()
        self.assertEqual(code, 1)
        self.assertIn("INV-01: page 'start/plugin' is missing from: disk", out)

    def test_a_sidebar_entry_with_no_page_is_named(self):
        code, out = Tree(config=CONFIG.replace("'start/plugin'", "'start/plugin', 'start/ghost'")).run()
        self.assertEqual(code, 1)
        self.assertIn("'start/ghost' is missing from: disk, plan", out)

    def test_a_page_on_disk_outside_the_sidebar_is_named(self):
        pages = dict(PAGES, **{"extra.md": "<!-- doc_type: reference -->\n\n# E\n"})
        code, out = Tree(pages).run()
        self.assertEqual(code, 1)
        self.assertIn("'extra' is missing from: sidebar, plan", out)

    def test_a_missing_declaration_and_a_missing_tier_are_findings(self):
        pages = dict(PAGES, **{"start/plugin.md": "# Plug\n"})
        self.assertIn("INV-02: no doc_type", Tree(pages).run()[1])
        pages = dict(PAGES, **{"start/plugin.md": "<!-- doc_type: how-to -->\n\n# Plug\n"})
        self.assertIn("INV-02: doc_type how-to needs a doc_tier", Tree(pages).run()[1])

    def test_a_declaration_after_line_12_does_not_count(self):
        pages = dict(PAGES, **{"start/plugin.md": "\n" * 12 + "<!-- doc_type: how-to -->\n"})
        self.assertIn("INV-02: no doc_type", Tree(pages).run()[1])

    def test_a_type_that_differs_from_the_table_is_a_finding(self):
        pages = dict(PAGES, **{"troubleshooting/find.md": "<!-- doc_type: reference -->\n\n# Find\n"})
        self.assertIn("INV-03: doc_type reference differs from the inventory (troubleshooting)", Tree(pages).run()[1])

    def test_a_linked_heading_needs_an_explicit_id(self):
        pages = dict(PAGES, **{"start/plugin.md": PAGES["start/plugin.md"] + "\nSee [lib](library.mdx#lib) and [x](library.mdx#other).\n"})
        code, out = Tree(pages).run()
        self.assertEqual(code, 1)
        self.assertEqual(out.count("INV-04"), 1)
        self.assertIn("#other", out)

    def test_a_link_inside_a_fence_is_ignored(self):
        pages = dict(PAGES, **{"start/plugin.md": PAGES["start/plugin.md"] + "\n```md\n[x](library.mdx#nope)\n```\n"})
        self.assertEqual(Tree(pages).run()[0], 0)

    def test_empty_inputs_are_a_finding_not_a_pass(self):
        code, out = Tree(pages={}).run()
        self.assertEqual(code, 1)
        self.assertIn("INV-00", out)

    def test_a_sidebar_group_built_from_the_api_data_adds_no_slug(self):
        config = CONFIG.replace(
            "    { label: 'Home', link: '/' },",
            "    { label: 'Home', link: '/' },\n    { label: 'API', items: apiSidebar() },",
        )
        self.assertIn("items: apiSidebar()", config)
        self.assertEqual(Tree(config=config).run(), (0, ""))

    def test_a_literal_api_link_inside_an_items_array_is_read_as_a_page(self):
        config = CONFIG.replace(
            "    { label: 'Home', link: '/' },",
            "    { label: 'Home', link: '/' },\n    { label: 'API', items: [{ label: 'Library', link: '/api/library/' }] },",
        )
        code, out = Tree(config=config).run()
        self.assertEqual(code, 1)
        self.assertIn("page 'Library' is missing from: disk, plan", out)
        self.assertIn("page '/api/library/' is missing from: disk, plan", out)

    def test_a_missing_input_exits_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(docs_inventory.main(["check", "--root", tmp]), 2)

    def test_the_repository_inventory_passes(self):
        self.assertEqual(docs_inventory.main(["check"]), 0)


if __name__ == "__main__":
    unittest.main()
