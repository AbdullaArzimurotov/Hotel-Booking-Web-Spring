const themeToggle = document.querySelector('#themeToggle');
const themeIcon = document.querySelector('#themeIcon');

function updateThemeIcon() {
    const dark = document.documentElement.dataset.bsTheme === 'dark';
    themeIcon.classList.toggle('bi-moon-fill', !dark);
    themeIcon.classList.toggle('bi-sun-fill', dark);
    themeToggle.setAttribute('aria-pressed', String(dark));
}
updateThemeIcon();
themeToggle.addEventListener('click', () => {
    const theme = document.documentElement.dataset.bsTheme === 'dark' ? 'light' : 'dark';
    document.documentElement.dataset.bsTheme = theme;
    localStorage.setItem('aura-web-theme', theme);
    updateThemeIcon();
});

document.querySelectorAll('[data-language]').forEach(link => {
    const target = new URL(location.href);
    target.searchParams.set('lang', link.dataset.language);
    link.href = target.href;
});

document.querySelectorAll('[data-gallery-image]').forEach(button => {
    button.addEventListener('click', () => {
        document.querySelector('#gallery-main').src = button.querySelector('img').src;
        document.querySelectorAll('[data-gallery-image]').forEach(item => {
            item.setAttribute('aria-pressed', String(item === button));
        });
    });
});

const quote = document.querySelector('[data-booking-quote]');
if (quote) {
    const total = quote.querySelector('#booking-total');
    const expected = quote.querySelector('[name="expectedTotal"]');
    const transfer = quote.querySelector('[name="transfer"]');
    const transferFields = quote.querySelector('#transfer-fields');
    const formatter = new Intl.NumberFormat(document.documentElement.lang, { style: 'currency', currency: 'RUB' });
    function updateQuote() {
        let cents = Math.round(Number(quote.dataset.base) * 100);
        quote.querySelectorAll('[data-extra-price]:checked').forEach(input => {
            cents += Math.round(Number(input.dataset.extraPrice) * 100);
        });
        if (transferFields) {
            transferFields.hidden = !transfer.checked;
            transferFields.disabled = !transfer.checked;
            transferFields.querySelectorAll('input').forEach(input => { input.required = transfer.checked; });
        }
        total.textContent = formatter.format(cents / 100);
        expected.value = (cents / 100).toFixed(2);
    }
    quote.addEventListener('change', updateQuote);
    updateQuote();
}

document.querySelector('[data-print]')?.addEventListener('click', () => window.print());

document.querySelectorAll('[data-filter-table]').forEach(input => {
    const rows = document.getElementById(input.dataset.filterTable).rows;
    input.addEventListener('input', () => {
        const search = input.value.trim().toLocaleLowerCase();
        Array.from(rows).forEach(row => {
            row.hidden = !row.textContent.toLocaleLowerCase().includes(search);
        });
    });
});

document.querySelectorAll('[data-task-filter]').forEach(filter => {
    filter.addEventListener('change', () => {
        document.querySelectorAll('[data-task-status]').forEach(task => {
            task.hidden = filter.value !== 'all' && task.dataset.taskStatus !== filter.value;
        });
    });
});
