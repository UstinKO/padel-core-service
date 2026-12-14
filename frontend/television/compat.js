const node = window.Element.prototype;
function content(values) {
  const fragment = document.createDocumentFragment();
  Array.from(values).forEach((value) => {
    fragment.appendChild(
      value instanceof window.Node ? value : document.createTextNode(String(value)),
    );
  });
  return fragment;
}
if (!node.append) {
  node.append = function () {
    this.appendChild(content(arguments));
  };
}
if (!node.prepend) {
  node.prepend = function () {
    this.insertBefore(content(arguments), this.firstChild);
  };
}
if (!node.replaceChildren) {
  node.replaceChildren = function () {
    const next = content(arguments);
    while (this.firstChild) this.removeChild(this.firstChild);
    this.appendChild(next);
  };
}
if (!node.matches) {
  node.matches = node.msMatchesSelector || node.webkitMatchesSelector;
}
function closestMatch(current, selector) {
  while (current) {
    if (current.matches(selector)) return current;
    current = current.parentElement;
  }
  return null;
}
if (!node.closest) {
  node.closest = function (selector) {
    return closestMatch(this, selector);
  };
}
if (!window.CSS || !window.CSS.supports || !window.CSS.supports('display', 'grid')) {
  document.documentElement.classList.add('tv-legacy-layout');
}
