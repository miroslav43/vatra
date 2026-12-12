// Construirea elementelor doar cu createElement și textContent: nimic de la server nu devine HTML.

/**
 * el('p', {className: 'note', text: 'Salut'}, [copii]); `attrs` doar pentru valori fixe din cod
 * (type, role, aria-*), niciodată pentru date de la server.
 */
export function el(tag, options = {}, children = []) {
  const node = document.createElement(tag);
  if (options.className) node.className = options.className;
  if (options.text != null) node.textContent = options.text;
  Object.entries(options.attrs ?? {}).forEach(([name, value]) => node.setAttribute(name, value));
  if (options.onClick) node.addEventListener('click', options.onClick);
  node.append(...children.filter(Boolean));
  return node;
}

export function button(text, className, onClick, disabled = false) {
  const node = el('button', { className: `button ${className}`, text, attrs: { type: 'button' }, onClick });
  node.disabled = disabled;
  return node;
}

/** Un mesaj de eroare sau de confirmare; ascuns când textul e gol. */
export function showMessage(node, text) {
  node.textContent = text ?? '';
  node.hidden = !text;
}
