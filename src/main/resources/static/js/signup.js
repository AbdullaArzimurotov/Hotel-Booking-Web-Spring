const form = document.getElementById('signup-form');
const identity = document.getElementById('signup-identity');
const contact = document.getElementById('signup-contact');
const next = document.getElementById('signup-next');
const back = document.getElementById('signup-back');

function showContact(show, moveFocus = true) {
    identity.hidden = show;
    contact.hidden = !show;
    for (const input of contact.querySelectorAll('input')) {
        input.disabled = !show;
    }
    if (moveFocus) {
        (show ? contact : identity).querySelector('input').focus();
    }
}

next.hidden = false;
back.hidden = false;
showContact(form.dataset.contactErrors === 'true', false);

function advance() {
    if (identity.querySelector('input:invalid')) {
        form.reportValidity();
        return;
    }
    showContact(true);
}

next.addEventListener('click', advance);
back.addEventListener('click', () => showContact(false));
form.addEventListener('submit', event => {
    if (contact.hidden) {
        event.preventDefault();
        advance();
    }
});
