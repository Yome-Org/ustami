import React from 'react';
import { useLoaderData } from 'react-router';

/** The little Markdown that PRIVACY.md uses: headings, paragraphs, lists, bold, code and links. */
const inline = (text: string) => text.split(/(\*\*[^*]+\*\*|`[^`]+`|\[[^\]]+\]\([^)]+\))/).map((piece, index) => {
  const link = piece.match(/^\[([^\]]+)\]\(([^)]+)\)$/);
  if (link) return <a key={index} href={link[2]} rel="noopener">{link[1]}</a>;
  if (piece.startsWith('**')) return <strong key={index}>{piece.slice(2, -2)}</strong>;
  if (piece.startsWith('`')) return <code key={index}>{piece.slice(1, -1)}</code>;
  return piece;
});
export function Privacy() {
  const {markdown} = useLoaderData() as {markdown: string};
  const blocks = markdown.trim().split(/\n{2,}/);
  return <article className="document" lang="en">{blocks.map((block, index) => {
    if (block.startsWith('# ')) return <h1 key={index}>{block.slice(2)}</h1>;
    if (block.startsWith('## ')) return <h2 key={index}>{block.slice(3)}</h2>;
    if (block.startsWith('- ')) return <ul key={index}>{block.split(/\n(?=- )/).map((item, at) => <li key={at}>{inline(item.slice(2))}</li>)}</ul>;
    return <p key={index}>{inline(block)}</p>;
  })}</article>;
}
