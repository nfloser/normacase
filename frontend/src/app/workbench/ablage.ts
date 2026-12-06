import { Folder } from './api';

/** view ID of an own folder in the navigation */
export const FOLDER_PREFIX = 'folder:';

/** colour presets as in the former case explorer */
export const COLOR_PRESETS: readonly { id: string; hex: string }[] = [
  // mid tones with at least 3 to 1 contrast on light and dark surfaces, matching the queue colour family
  { id: 'blue', hex: '#4f7fc0' },
  { id: 'teal', hex: '#2f8a99' },
  { id: 'green', hex: '#3f8f5a' },
  { id: 'amber', hex: '#b07a12' },
  { id: 'purple', hex: '#8a6bc1' },
  { id: 'rose', hex: '#c0577c' },
];

/** default queue colours like the dots in the navigation */
export const DEFAULT_QUEUE_COLORS: Readonly<Record<string, string>> = {
  review: '#3f6fb0', clarification: '#a17d00', conflict: '#c76a22', technical: '#c0453a', documents: '#7a5aa8',
};

export interface AblageDialog {
  readonly kind: 'folder' | 'rename' | 'delete' | 'move' | 'color' | 'note' | 'queueColor' | 'approve';
  readonly ids: string[];
  readonly folderId: string;
  readonly parentId: string | null;
  readonly label: string;
  readonly color: string;
  readonly note: string;
  readonly queue: string;
}

export type TreeFolder = Folder & { readonly depth: number };

/** folders in tree order, alphabetical per level, with depth for indentation */
export function folderTree(folders: readonly Folder[]): TreeFolder[] {
  const sorted = [...folders].sort((a, b) => a.label.localeCompare(b.label, 'de-DE', { sensitivity: 'base' }) || a.id.localeCompare(b.id));
  const out: TreeFolder[] = [];
  const known = new Set(folders.map((f) => f.id));
  const visit = (parent: string | null, depth: number) => {
    for (const f of sorted.filter((x) => (x.parentId && known.has(x.parentId) ? x.parentId : null) === parent)) {
      out.push({ ...f, depth });
      if (depth < 8) visit(f.id, depth + 1);
    }
  };
  visit(null, 0);
  return out;
}

/** saved queries may point to bookmarks, without own folder or an existing folder */
export function isPersonalView(view: string, folders: readonly Folder[]): boolean {
  return view === 'bookmarks' || view === 'unfiled'
    || (view.startsWith(FOLDER_PREFIX) && folders.some((f) => FOLDER_PREFIX + f.id === view));
}
