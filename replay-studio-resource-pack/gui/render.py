"""Draws the images of the GUI: renders src/gui.html with a headless Chromium (Edge or Chrome) at
PIXELS pixels per unit and writes the PNG files next to layout.properties. Run it after changing
src/; the PNG files are committed, so the build needs no browser."""
import concurrent.futures
import pathlib
import shutil
import subprocess
import sys
import tempfile

PIXELS = 2  # per unit; keep it equal to `scale` in layout.properties
HERE = pathlib.Path(__file__).resolve().parent
CANDIDATES = [
    r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe',
    r'C:\Program Files\Microsoft\Edge\Application\msedge.exe',
    r'C:\Program Files\Google\Chrome\Application\chrome.exe',
]


def browser():
    for found in CANDIDATES:
        if pathlib.Path(found).is_file():
            return found
    core = sorted(pathlib.Path(r'C:\Program Files (x86)\Microsoft\EdgeCore').glob('*/msedge.exe'))
    if core:
        return str(core[-1])
    for name in ('msedge', 'chrome', 'chromium', 'google-chrome'):
        if shutil.which(name):
            return shutil.which(name)
    sys.exit('No Edge or Chrome found')


def render(exe, name, width, height):
    out = HERE / f'{name}.png'
    with tempfile.TemporaryDirectory() as profile:
        subprocess.run([
            exe, '--headless=new', '--disable-gpu', '--hide-scrollbars', f'--user-data-dir={profile}',
            '--default-background-color=00000000', f'--force-device-scale-factor={PIXELS}',
            f'--window-size={width},{height}', f'--screenshot={out}',
            (HERE / 'src' / 'gui.html').as_uri() + f'?asset={name}',
        ], check=True, capture_output=True)
    return name


if __name__ == '__main__':
    exe = browser()
    jobs = []
    for line in (HERE / 'src' / 'assets.txt').read_text(encoding='utf-8').splitlines():
        if line.strip() and not line.startswith('#'):
            name, width, height = line.split()
            jobs.append((name, int(width), int(height)))
    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        for done in pool.map(lambda job: render(exe, *job), jobs):
            print(done)
