(function () {
    var page = document.querySelector('.login');
    var container = page && page.querySelector('.form-container');
    var form = container && container.querySelector('form[name="loginForm"]');
    if (!form || !form.querySelector('#userAccount') || !form.querySelector('#userPassword[type="password"]') ||
        !form.querySelector('#encoded[type="hidden"]') || !page.querySelector('.footer') ||
        page.hasAttribute('data-breeze-qz-login')) return;

    // The portal root and the /jsxsd/ entrance use different login button IDs.
    if (!form.querySelector('#dl, #btn-login')) return;

    // Keep the school's original vertical offset for absolute positioning. The card and footer
    // then participate in document flow, so the user can scroll to the entire form on short screens.
    if (getComputedStyle(container).position === 'absolute') {
        var top = container.getBoundingClientRect().top - page.getBoundingClientRect().top;
        page.style.setProperty('--breeze-login-top', Math.max(0, top) + 'px');
        page.setAttribute('data-breeze-position-login', '');
    }
    page.setAttribute('data-breeze-qz-login', '');

    var style = document.createElement('style');
    style.id = 'breeze-qz-login-layout';
    style.textContent = [
        '.login[data-breeze-qz-login] { display: flex; flex-direction: column; height: auto !important;',
        'min-height: 100vh; overflow: visible !important; }',
        '.login[data-breeze-qz-login] > .form-container, .login[data-breeze-qz-login] > .footer { flex-shrink: 0; }',
        '.login[data-breeze-position-login] > .form-container { position: relative !important;',
        'top: auto !important; right: auto !important; bottom: auto !important; left: auto !important;',
        'align-self: center; max-width: 100%; margin-top: var(--breeze-login-top); }',
        '.login[data-breeze-qz-login] .layui-form { height: auto !important; max-width: 100%;',
        'overflow: visible !important; padding-bottom: 16px; }',
        '.login[data-breeze-qz-login] > .footer { position: relative !important; bottom: auto !important;',
        'height: auto !important; margin-top: auto; }'
    ].join('\n');
    (document.head || document.documentElement).appendChild(style);
}());
