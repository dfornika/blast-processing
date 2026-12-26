import { defineConfig } from 'astro/config';
import { unified } from '@astrojs/markdown-remark';
import { docsLinks } from './src/lib/docs-links.mjs';

export default defineConfig({
  site: 'https://dfornika.github.io',
  base: '/blast-processing',
  trailingSlash: 'always',
  markdown: { processor: unified({ rehypePlugins: [docsLinks] }) },
});
