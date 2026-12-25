"""Writes the window art: textures, glyphs and fonts into mysterria-resources, the data files the plugin reads into
src/main/resources/gui. Each window is a module win_<name>.py with window() -> kit.Window.

    MC_CLIENT_JAR=client.jar python tools/gui/art.py [--pack DIR] [NAME ...]      # no name = every window

DIR is mysterria-resources/pack ($WIIC_PACK, default ../mysterria-resources/pack beside this repo).
The same input gives the same bytes (docs/windows.md)."""
import argparse
import importlib
import os
import pathlib
import sys

sys.dont_write_bytecode = True
HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import kit
import pixels

REPO = HERE.parents[1]
GUI = REPO / 'src' / 'main' / 'resources' / 'gui'


def write_letters():
    """The advance of every letter that is not 6, for Art.width: gui/widths.txt, "<code point> <advance>"."""
    widths = sorted((ord(c), adv) for c, (_, adv, _) in pixels.font().g.items() if adv != 6)
    GUI.mkdir(parents=True, exist_ok=True)
    (GUI / 'widths.txt').write_text(''.join(f'{c} {a}\n' for c, a in widths), encoding='utf-8', newline='\n')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('names', nargs='*')
    parser.add_argument('--pack', default=os.environ.get('WIIC_PACK', REPO.parent / 'mysterria-resources' / 'pack'))
    args = parser.parse_args()
    pack = pathlib.Path(args.pack).resolve()
    assert (pack.parent / 'glyphs').is_dir(), f'{pack} is not mysterria-resources/pack'
    names = args.names or sorted(p.stem[4:] for p in HERE.glob('win_*.py'))
    write_letters()
    for name in names:
        window = importlib.import_module(f'win_{name}').window()
        assert window.name == name, (name, window.name)
        print(f'{name}: {kit.write(window, pack, GUI / "art")} glyphs')


if __name__ == '__main__':
    main()
