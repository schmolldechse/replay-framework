// Icons from Lucide (ISC license), on a 24 unit grid. Paths with fill="currentColor" are filled.
const paths = {
  sort: `<path d="m21 16-4 4-4-4"/><path d="M17 20V4"/><path d="m3 8 4-4 4 4"/><path d="M7 4v16"/>`,
  period: `<path d="M8 2v4"/><path d="M16 2v4"/><rect width="18" height="18" x="3" y="4" rx="2"/><path d="M3 10h18"/>`,
  length: `<circle cx="12" cy="12" r="10"/><path d="M12 6v6l4 2"/>`,
  status: `<circle cx="12" cy="12" r="10"/><path d="m9 12 2 2 4-4"/>`,
  reset: `<path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/>`,
  back: `<path d="m12 19-7-7 7-7"/><path d="M19 12H5"/>`,
  copy: `<rect width="14" height="14" x="8" y="8" rx="2" ry="2"/><path d="M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2"/>`,
  trash: `<path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/>`,
  menu: `<path d="M4 7h16M4 12h16M4 17h10"/>`,
  refresh: `<path d="M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/>`,
  search: `<circle cx="11" cy="11" r="7.5"/><path d="m21 21-4.3-4.3"/>`,
  right: `<path d="m9 18 6-6-6-6"/>`,
  left: `<path d="m15 18-6-6 6-6"/>`,
  x: `<path d="M18 6 6 18M6 6l12 12"/>`,
  warn: `<path d="m21.7 18-8-14a2 2 0 0 0-3.5 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.7-3"/><path d="M12 9v4M12 17h.01"/>`,
  replay: `<path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/>`
    + `<path fill="currentColor" stroke="none" d="M10 8.8v6.4a.6.6 0 0 0 .9.5l5.3-3.2a.6.6 0 0 0 0-1l-5.3-3.2a.6.6 0 0 0-.9.5z"/>`,
  play: `<path fill="currentColor" stroke="none" d="M7 4.5v15a1 1 0 0 0 1.5.9l12.5-7.5a1 1 0 0 0 0-1.8L8.5 3.6A1 1 0 0 0 7 4.5z"/>`,
};

export type Icon = keyof typeof paths;

/** An icon of `size` units with its top left corner at x, y. */
export function icon(name: Icon, x: number, y: number, size: number, color: string): string {
  return `<g transform="translate(${x} ${y}) scale(${size / 24})" fill="none" stroke="${color}" color="${color}" `
    + `stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${paths[name]}</g>`;
}
