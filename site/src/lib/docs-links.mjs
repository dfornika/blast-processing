// The articles live in docs/, where GitHub shows them too. Their links are
// relative to that folder, so here they're pointed at the site's own pages, or
// at GitHub for anything that isn't on the site.
const base = '/blast-processing';
const home = 'https://dfornika.github.io/blast-processing/';
const repo = 'https://github.com/dfornika/blast-processing/blob/main';

function rewrite(href) {
  if (/^(https?:|#|mailto:)/.test(href)) return href;
  const [path, hash] = href.split('#');
  const tail = hash ? `#${hash}` : '';
  const article = path.match(/^([\w-]+)\.md$/);
  if (article) return `${base}/stories/${article[1]}/${tail}`;
  return `${repo}/${path.replace(/^\.\.\//, '')}${tail}`;
}

const links = (node) => node.properties?.href?.startsWith?.(home) || (node.children ?? []).some(links);

export function docsLinks() {
  return (tree) => {
    let titled = false;
    const walk = (node) => {
      if (!node.children) return;
      node.children = node.children.filter((child) => {
        // the page has its own title
        if (!titled && child.tagName === 'h1') { titled = true; return false; }
        // nor does it need to say where to find itself
        return !(child.tagName === 'p' && links(child));
      });
      for (const [i, child] of node.children.entries()) {
        if (child.tagName === 'a' && child.properties?.href) child.properties.href = rewrite(String(child.properties.href));
        walk(child);
        // wide tables scroll by themselves on a phone
        if (child.tagName === 'table') {
          node.children[i] = { type: 'element', tagName: 'div', properties: { className: ['table'], tabIndex: 0 }, children: [child] };
        }
      }
    };
    walk(tree);
  };
}
