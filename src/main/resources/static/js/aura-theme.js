(() => {
    const saved = localStorage.getItem('aura-web-theme');
    const dark = window.matchMedia('(prefers-color-scheme: dark)').matches;
    document.documentElement.dataset.bsTheme = saved === 'light' || saved === 'dark' ? saved : (dark ? 'dark' : 'light');
})();
