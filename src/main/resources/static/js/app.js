(() => {
    'use strict';

    const API_URL = '/api/books';

    // Tiempo mínimo que se muestran los skeletons. Con datos en memoria la
    // respuesta es casi instantánea y el skeleton no llegaría a verse; cuando
    // se conecte la base de datos este valor se puede bajar o quitar.
    const MIN_SKELETON_MS = 600;
    const SKELETON_CARDS = 6;

    // Ruta del detalle en el hash de la URL. Permite compartir el
    // enlace y cerrar el detalle con el boton "atras" del navegador.
    const DETAIL_HASH = /^#obra\/(.+)$/;

    const FORMATS = {
        BOOK: 'Libro',
        COMIC: 'Cómic',
        MANGA: 'Manga'
    };

    const STATUSES = {
        ONGOING: 'En publicación',
        COMPLETED: 'Finalizado',
        HIATUS: 'En pausa',
        CANCELLED: 'Cancelado'
    };

    function getCsrfToken() {
        const cookie = document.cookie
            .split('; ')
            .find(row => row.startsWith('XSRF-TOKEN='));

        return cookie
            ? decodeURIComponent(cookie.substring('XSRF-TOKEN='.length))
            : null;
    }

    function csrfHeaders(headers = {}) {
        const token = getCsrfToken();

        return token
            ? { ...headers, 'X-XSRF-TOKEN': token }
            : headers;
    }

    const state = {
        books: [],
        currentUser: null,
        catalogQuery: '',
        catalogFormat: '',
        catalogStatus: ''
    };

    const els = {
        content: document.getElementById('content'),
        summary: document.getElementById('summary'),
        catalogFilterForm: document.getElementById('catalog-filter-form'),
        catalogQuery: document.getElementById('catalog-query'),
        catalogFormat: document.getElementById('catalog-format'),
        catalogStatus: document.getElementById('catalog-status'),
        catalogClear: document.getElementById('catalog-clear'),
        detail: document.getElementById('detail'),
        detailBody: document.getElementById('detail-body'),
        detailClose: document.getElementById('detail-close'),
        authDialog: document.getElementById('auth-dialog'),
        authHeading: document.getElementById('auth-heading'),
        authClose: document.getElementById('auth-close'),
        registerButton: document.getElementById('register-button'),
        loginButton: document.getElementById('login-button'),
        registerForm: document.getElementById('register-form'),
        authStatus: document.getElementById('auth-status'),
        registerSubmit: document.getElementById('register-submit'),
        loginForm: document.getElementById('login-form'),
        loginUsername: document.getElementById('login-username'),
        loginPassword: document.getElementById('login-password'),
        loginStatus: document.getElementById('login-status'),
        loginSubmit: document.getElementById('login-submit'),
        switchToLogin: document.getElementById('switch-to-login'),
        switchToRegister: document.getElementById('switch-to-register'),
        accountUser: document.getElementById('account-user'),
        logoutButton: document.getElementById('logout-button'),
    };

    /* ---------- Utilidades de DOM (textContent: nunca innerHTML con datos) ---------- */

    function el(tag, { className, text, attrs } = {}, children = []) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined) node.textContent = text;
        if (attrs) Object.entries(attrs).forEach(([k, v]) => node.setAttribute(k, v));
        children.forEach(child => node.appendChild(child));
        return node;
    }

    const normalize = value =>
        value.toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');

    /* ---------- Skeletons ---------- */

    function skeletonCard() {
        return el('article', { className: 'card is-skeleton', attrs: { 'aria-hidden': 'true' } }, [
            el('div', { className: 'skeleton sk-title' }),
            el('div', { className: 'skeleton sk-line' }),
            el('div', { className: 'skeleton sk-line-s' }),
            el('div', { className: 'badges' }, [
                el('div', { className: 'skeleton sk-badge' }),
                el('div', { className: 'skeleton sk-badge' })
            ])
        ]);
    }

    function showSkeletons() {
        els.content.setAttribute('aria-busy', 'true');
        els.summary.textContent = 'Cargando catálogo…';

        const grid = el('div', { className: 'grid' });
        for (let i = 0; i < SKELETON_CARDS; i++) grid.appendChild(skeletonCard());

        els.content.replaceChildren(
            el('div', { className: 'group' }, [el('div', { className: 'skeleton sk-heading' }), grid])
        );
    }

    /* ---------- Render ---------- */

    function badges(book) {
        return el('div', { className: 'badges' }, [
            el('span', {
                className: 'badge',
                text: FORMATS[book.format] ?? book.format,
                attrs: { 'data-format': book.format }
            }),
            el('span', {
                className: 'badge',
                text: STATUSES[book.status] ?? book.status,
                attrs: { 'data-status': book.status }
            })
        ]);
    }

    function bookCard(book) {
        // El titulo es un enlace al detalle; con CSS su area cubre toda la tarjeta.
        return el('article', { className: 'card', attrs: { 'data-format': book.format } }, [
            el('h3', { className: 'card-title' }, [
                el('a', {
                    className: 'card-link',
                    text: book.title,
                    attrs: { href: `#obra/${book.id}` }
                })
            ]),
            el('p', { className: 'card-author', text: book.author }),
            el('p', { className: 'card-genre', text: book.genre }),
            badges(book)
        ]);
    }

    function groupLabel(book) {
        return book.genre;
    }

    function groupBooks(books) {
        const groups = new Map();
        books.forEach(book => {
            const label = groupLabel(book);
            if (!groups.has(label)) groups.set(label, []);
            groups.get(label).push(book);
        });
        return [...groups.entries()].sort((a, b) => a[0].localeCompare(b[0], 'es'));
    }

    function hasActiveCatalogFilters() {
        return Boolean(
            state.catalogQuery.trim()
            || state.catalogFormat
            || state.catalogStatus
        );
    }

    function updateClearFiltersButton() {
        if (els.catalogClear) {
            els.catalogClear.hidden = !hasActiveCatalogFilters();
        }
    }

    function render() {
        const books = state.books;
        const filtering = hasActiveCatalogFilters();
        els.content.setAttribute('aria-busy', 'false');
        updateClearFiltersButton();

        if (filtering) {
            els.summary.textContent =
                `${books.length} ${books.length === 1 ? 'resultado' : 'resultados'} en tu catálogo`;
        } else {
            els.summary.textContent =
                `${books.length} ${books.length === 1 ? 'obra guardada' : 'obras guardadas'}`;
        }

        if (books.length === 0) {
            if (filtering) {
                const resetBtn = el('button', {
                    className: 'btn btn-secondary',
                    text: 'Limpiar filtros',
                    attrs: { type: 'button' }
                });
                resetBtn.addEventListener('click', clearCatalogFilters);
                els.content.replaceChildren(el('div', { className: 'state' }, [
                    el('h2', { text: 'Sin coincidencias en tu catálogo' }),
                    el('p', {
                        text: state.catalogQuery.trim()
                            ? `No encontramos obras guardadas para «${state.catalogQuery.trim()}» con los filtros seleccionados.`
                            : 'Ninguna obra guardada coincide con el formato o estatus seleccionados.'
                    }),
                    resetBtn
                ]));
            } else {
                els.content.replaceChildren(el('div', { className: 'state' }, [
                    el('h2', { text: 'Tu catálogo todavía está vacío' }),
                    el('p', {
                        text: 'Busca una obra arriba en «Descubrir nuevas lecturas», ábrela y pulsa «Guardar en mi catálogo» para organizar tus lecturas y valorarlas.'
                    })
                ]));
            }
            return;
        }

        els.content.replaceChildren(...groupBooks(books).map(([label, items]) =>
            el('section', { className: 'group' }, [
                el('h2', { className: 'group-title' }, [
                    el('span', { text: label }),
                    el('span', { className: 'group-count', text: `${items.length} ${items.length === 1 ? 'obra' : 'obras'}` })
                ]),
                el('div', { className: 'grid' }, items.map(bookCard))
            ])
        ));
    }

    /* ---------- Detalle de una obra ---------- */

    let latestDetailRequest = 0;

    function showDetailSkeleton() {
        els.detailBody.setAttribute('aria-busy', 'true');
        els.detailBody.replaceChildren(el('div', { attrs: { 'aria-hidden': 'true' } }, [
            el('div', { className: 'skeleton sk-title' }),
            el('div', { className: 'skeleton sk-line' }),
            el('div', { className: 'skeleton sk-line-s' }),
            el('div', { className: 'badges' }, [
                el('div', { className: 'skeleton sk-badge' }),
                el('div', { className: 'skeleton sk-badge' })
            ])
        ]));
    }

    async function loadRecommendations(bookId) {
        const recommendationsContainer =
            els.detailBody.querySelector('.detail-recommendations');

        if (!recommendationsContainer) {
            return;
        }

        recommendationsContainer.replaceChildren(
            el('p', {
                className: 'detail-state',
                text: 'Cargando recomendaciones...'
            })
        );

        try {
            const response = await fetch(
                `${API_URL}/${encodeURIComponent(bookId)}/recommendations`
            );

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }

            const recommendations = await response.json();

            if (recommendations.length === 0) {
                recommendationsContainer.replaceChildren(
                    el('p', {
                        className: 'detail-state',
                        text: 'No hay recomendaciones disponibles para esta obra.'
                    })
                );
                return;
            }

            const list = el('ul', {
                className: 'recommendation-list'
            });

            recommendations.forEach(book => {
                const link = el('a', {
                    className: 'recommendation-link',
                    text: book.title,
                    attrs: {
                        href: `#obra/${book.id}`
                    }
                });

                list.append(
                    el('li', {
                        className: 'recommendation-item'
                    }, [
                        link,
                        el('span', {
                            className: 'recommendation-meta',
                            text: `${book.author} · ${
                                FORMATS[book.format] ?? book.format
                            }`
                        })
                    ])
                );
            });

            recommendationsContainer.replaceChildren(
                el('h3', {
                    className: 'detail-section-title',
                    text: 'También te puede interesar'
                }),
                list
            );

        } catch (error) {
            console.error(
                'Error al cargar las recomendaciones:',
                error
            );

            recommendationsContainer.replaceChildren(
                el('p', {
                    className: 'detail-state',
                    text: 'No se pudieron cargar las recomendaciones.'
                })
            );
        }
    }

    function buildRatingControl(bookId, existingScore) {
        if (!state.currentUser) {
            const loginPromptBtn = el('button', {
                className: 'link-button',
                text: 'Inicia sesión',
                attrs: { type: 'button' }
            });
            loginPromptBtn.addEventListener('click', () => {
                els.detail.close();
                openLoginModal();
            });
            return el('p', { className: 'rating-auth-hint' }, [
                loginPromptBtn,
                document.createTextNode(' para valorar esta obra del 1 al 10.')
            ]);
        }

        let selectedScore = existingScore ?? 8;
        const picker = el('div', {
            className: 'rating-picker',
            attrs: { role: 'radiogroup', 'aria-label': 'Puntuación del 1 al 10' }
        });

        const scoreButtons = [];
        for (let i = 1; i <= 10; i++) {
            const btn = el('button', {
                className: `score-pill${i === selectedScore ? ' is-selected' : ''}`,
                text: String(i),
                attrs: {
                    type: 'button',
                    role: 'radio',
                    'aria-checked': String(i === selectedScore)
                }
            });
            btn.addEventListener('click', () => {
                selectedScore = i;
                scoreButtons.forEach((b, idx) => {
                    const active = idx + 1 === selectedScore;
                    b.classList.toggle('is-selected', active);
                    b.setAttribute('aria-checked', String(active));
                });
            });
            scoreButtons.push(btn);
            picker.appendChild(btn);
        }

        const submitBtn = el('button', {
            className: 'btn',
            text: existingScore ? 'Actualizar mi valoración' : 'Guardar valoración',
            attrs: { type: 'button' }
        });

        const statusMsg = el('p', {
            className: 'rating-feedback',
            text: existingScore
                ? `Tu valoración actual: ${existingScore}/10. Puedes elegir otro número para actualizarla.`
                : 'Elige una puntuación del 1 al 10:',
            attrs: { role: 'status', 'aria-live': 'polite' }
        });

        submitBtn.addEventListener('click', async () => {
            submitBtn.disabled = true;
            statusMsg.textContent = 'Guardando valoración…';
            try {
                const response = await fetch('/api/ratings', {
                    method: 'POST',
                    headers: csrfHeaders({ 'Content-Type': 'application/json' }),
                    body: JSON.stringify({ bookId, score: selectedScore })
                });

                if (!response.ok) {
                    const err = await response.json().catch(() => null);
                    throw new Error(
                        err?.detail || err?.message || 'No se pudo guardar la valoración.'
                    );
                }

                await loadRatings(bookId);
            } catch (error) {
                statusMsg.textContent = error.message;
                submitBtn.disabled = false;
            }
        });

        return el('div', { className: 'rating-form-box' }, [
            statusMsg,
            picker,
            submitBtn
        ]);
    }

    async function loadRatings(bookId) {
        const ratingsContainer = els.detailBody.querySelector('.detail-ratings');

        if (!ratingsContainer) {
            return;
        }

        ratingsContainer.replaceChildren(
            el('h3', {
                className: 'detail-section-title',
                text: 'Valoraciones'
            }),
            el('p', {
                className: 'detail-state',
                text: 'Cargando valoraciones...'
            })
        );

        try {
            const response = await fetch(`/api/ratings/book/${bookId}`);

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }

            const ratings = await response.json();
            const myRating = state.currentUser
                ? ratings.find(r => r.userId === state.currentUser.id)
                : null;
            const ratingControl = buildRatingControl(bookId, myRating?.score ?? null);

            if (ratings.length === 0) {
                ratingsContainer.replaceChildren(
                    el('h3', {
                        className: 'detail-section-title',
                        text: 'Valoraciones'
                    }),
                    el('p', {
                        className: 'detail-state',
                        text: 'Todavía no hay valoraciones para esta obra.'
                    }),
                    ratingControl
                );
                return;
            }

            const total = ratings.reduce(
                (sum, rating) => sum + rating.score,
                0
            );

            const average = total / ratings.length;

            const summary = el('div', {
                className: 'rating-summary'
            }, [
                el('strong', {
                    text: average.toFixed(1)
                }),
                el('span', {
                    text: ` / 10 · ${ratings.length} ${
                        ratings.length === 1
                            ? 'valoración'
                            : 'valoraciones'
                    }`
                })
            ]);

            const list = el('ul', {
                className: 'rating-list'
            });

            ratings.forEach((rating) => {
                const isMine = state.currentUser && rating.userId === state.currentUser.id;
                list.append(
                    el('li', {
                        className: `rating-item${isMine ? ' is-own' : ''}`
                    }, [
                        el('span', {
                            text: isMine
                                ? `Tú (${state.currentUser.username})`
                                : `Lector #${rating.userId}`
                        }),
                        el('strong', {
                            text: `${rating.score}/10`
                        })
                    ])
                );
            });

            ratingsContainer.replaceChildren(
                el('h3', {
                    className: 'detail-section-title',
                    text: 'Valoraciones'
                }),
                summary,
                ratingControl,
                list
            );
        } catch (error) {
            console.error('Error al cargar las valoraciones:', error);

            ratingsContainer.replaceChildren(
                el('h3', {
                    className: 'detail-section-title',
                    text: 'Valoraciones'
                }),
                el('p', {
                    className: 'detail-state',
                    text: 'No se pudieron cargar las valoraciones.'
                })
            );
        }
    }

    async function loadAvailability(bookId, content) {
        try {
            const response = await fetch(`${API_URL}/${encodeURIComponent(bookId)}/availability`);
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }

            const { status, offers } = await response.json();
            if (status === 'NO_INFORMATION') {
                content.textContent = 'Sin información confiable de ofertas físicas en México.';
                return;
            }

            const entries = offers.map(offer => {
                const url = new URL(offer.url);
                if (url.protocol !== 'https:') {
                    throw new Error('Enlace de oferta inválido');
                }

                const date = new Intl.DateTimeFormat('es-MX', {
                    dateStyle: 'long',
                    timeZone: 'UTC'
                }).format(new Date(offer.observedOn));
                return el('li', { className: 'availability-item' }, [
                    el('strong', { text: offer.edition }),
                    el('p', {
                        className: 'availability-meta',
                        text: `${offer.editionIdentifier} · ${offer.source} · Consultada el ${date}`
                    }),
                    el('a', { text: 'Ver oferta original', attrs: { href: url.href } })
                ]);
            });

            content.replaceChildren(
                el('p', { text: 'Oferta observada. La disponibilidad puede cambiar.' }),
                el('ul', { className: 'availability-list' }, entries)
            );
        } catch {
            content.textContent = 'No se pudo consultar la disponibilidad en este momento.';
        } finally {
            content.setAttribute('aria-busy', 'false');
        }
    }

    function renderDetail(book) {
        const row = (label, value) => [
            el('dt', { text: label }),
            el('dd', { text: value })
        ];

        const availabilityContent = el('div', {
            attrs: { 'aria-live': 'polite', 'aria-busy': 'true' },
            text: 'Cargando disponibilidad...'
        });
        const availabilitySection = el('section', {
            className: 'detail-availability',
            attrs: { 'aria-labelledby': 'availability-heading' }
        }, [
            el('h3', {
                id: 'availability-heading',
                className: 'detail-section-title',
                text: 'Disponibilidad física en México'
            }),
            availabilityContent
        ]);

        const ratingsSection = el('section', {
            className: 'detail-ratings',
            'aria-labelledby': 'ratings-heading'
        }, [
            el('h3', {
                id: 'ratings-heading',
                className: 'detail-section-title',
                text: 'Valoraciones'
            }),
            el('p', {
                className: 'detail-state',
                text: 'Cargando valoraciones...'
            })
        ]);

        const recommendationsSection = el('section', {
            className: 'detail-recommendations'
        }, [
            el('h3', {
                className: 'detail-section-title',
                text: 'También te puede interesar'
            }),
            el('p', {
                className: 'detail-state',
                text: 'Cargando recomendaciones...'
            })
        ]);

        els.detail.dataset.format = book.format;
        els.detailBody.setAttribute('aria-busy', 'false');

        const discoverEditions = el('button', { className: 'btn btn-secondary', text: 'Buscar ediciones y tiendas', attrs: { type: 'button' } });
        discoverEditions.addEventListener('click', () => {
            els.detail.close();
            window.dispatchEvent(new CustomEvent('catalog:discover', { detail: book.title }));
        });

        els.detailBody.replaceChildren(
            el('h2', {
                className: 'detail-title',
                text: book.title
            }),

            el('p', {
                className: 'card-author',
                text: book.author
            }),

            badges(book),

            el('dl', {
                className: 'detail-data'
            }, [
                ...row('Autor', book.author),
                ...row('Género', book.genre),
                ...row(
                    'Formato',
                    FORMATS[book.format] ?? book.format
                ),
                ...row(
                    'Estatus de publicación',
                    STATUSES[book.status] ?? book.status
                ),
                ...row(
                    'Identificador',
                    String(book.id)
                )
            ]),

            discoverEditions,
            availabilitySection,
            ratingsSection,
            recommendationsSection
        );
        return availabilityContent;
    }

    function renderDetailState(title, message, retryId) {
        delete els.detail.dataset.format;
        els.detailBody.setAttribute('aria-busy', 'false');

        const children = [el('h2', { text: title }), el('p', { text: message })];
        if (retryId !== undefined) {
            const retry = el('button', { className: 'btn', text: 'Reintentar', attrs: { type: 'button' } });
            retry.addEventListener('click', () => loadDetail(retryId));
            children.push(retry);
        }
        els.detailBody.replaceChildren(el('div', { className: 'state detail-state' }, children));
    }

    async function loadDetail(id) {
        showDetailSkeleton();

        try {
            const response = await fetch(`${API_URL}/${encodeURIComponent(id)}`);

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }

            const book = await response.json();

            const availabilityContent = renderDetail(book);

            els.detail.showModal();

            void loadAvailability(book.id, availabilityContent);
            await loadRatings(book.id);
            await loadRecommendations(book.id);
        } catch (error) {
            console.error('Error al cargar el detalle:', error);

            els.detailBody.setAttribute('aria-busy', 'false');
            els.detailBody.replaceChildren(
                el('p', {
                    className: 'detail-state',
                    text: 'No se pudo cargar el detalle de la obra.'
                })
            );
        }
    }

    // Abre o cierra el detalle segun el hash de la URL.
    function route() {
        const match = location.hash.match(DETAIL_HASH);

        if (match) {
            loadDetail(decodeURIComponent(match[1]));
        } else if (els.detail.open) {
            els.detail.close();
        }
    }

    function setupDetail() {
        els.detailClose.addEventListener('click', () => els.detail.close());

        // Clic fuera del contenido (sobre el fondo) cierra el detalle.
        els.detail.addEventListener('click', event => {
            if (event.target === els.detail) els.detail.close();
        });

        // Al cerrar (boton, Esc o fondo) se quita el hash sin agregar
        // otra entrada al historial.
        els.detail.addEventListener('close', () => {
            latestDetailRequest++;
            if (DETAIL_HASH.test(location.hash)) {
                history.replaceState(null, '', location.pathname + location.search);
            }
        });

        window.addEventListener('hashchange', route);
    }


    function renderAccount(user) {
        state.currentUser = user;

        const authenticated = user !== null;

        els.accountUser.hidden = !authenticated;
        els.accountUser.textContent = authenticated
            ? `Hola, ${user.username}`
            : '';

        els.loginButton.hidden = authenticated;
        els.registerButton.hidden = authenticated;
        els.logoutButton.hidden = !authenticated;
        window.dispatchEvent(new CustomEvent('catalog:account', { detail: user }));
    }

    async function loadCurrentUser() {
        try {
            const response = await fetch('/api/users/me');

            if (!response.ok) {
                renderAccount(null);
                return;
            }

            const user = await response.json();
            renderAccount(user);

        } catch (error) {
            console.error('Error al consultar la sesión:', error);
            renderAccount(null);
        }
    }


    function openRegisterModal() {
        els.authHeading.textContent = 'Crear cuenta';
        els.registerForm.hidden = false;
        els.loginForm.hidden = true;
        els.authStatus.textContent = '';
        els.registerForm.reset();
        if (!els.authDialog.open) els.authDialog.showModal();
    }

    function openLoginModal(prefillUsername = '') {
        els.authHeading.textContent = 'Iniciar sesión';
        els.registerForm.hidden = true;
        els.loginForm.hidden = false;
        els.authStatus.textContent = '';
        els.loginStatus.textContent = '';
        els.loginForm.reset();
        if (prefillUsername) {
            els.loginUsername.value = prefillUsername;
        }
        if (!els.authDialog.open) els.authDialog.showModal();
    }

    function setupAuth() {
        els.registerButton.addEventListener('click', () => openRegisterModal());
        els.loginButton.addEventListener('click', () => openLoginModal());

        if (els.switchToLogin) {
            els.switchToLogin.addEventListener('click', () => openLoginModal());
        }
        if (els.switchToRegister) {
            els.switchToRegister.addEventListener('click', () => openRegisterModal());
        }

        window.addEventListener('catalog:open-login', () => openLoginModal());

        els.authClose.addEventListener('click', () => {
            els.authDialog.close();
        });

        els.authDialog.addEventListener('click', event => {
            if (event.target === els.authDialog) {
                els.authDialog.close();
            }
        });

        els.registerForm.addEventListener('submit', async event => {
            event.preventDefault();

            const username = document
                .getElementById('register-username').value.trim();

            const email = document
                .getElementById('register-email').value.trim();

            const password = document
                .getElementById('register-password').value;

            els.registerSubmit.disabled = true;
            els.authStatus.textContent = 'Creando cuenta…';

            try {
                const response = await fetch('/api/users/register', {
                    method: 'POST',
                    headers: csrfHeaders({
                        'Content-Type': 'application/json'
                    }),
                    body: JSON.stringify({
                        username,
                        email,
                        password
                    })
                });

                if (!response.ok) {
                    const error = await response.json().catch(() => null);
                    throw new Error(
                        error?.detail
                        || error?.message
                        || 'No se pudo crear la cuenta.'
                    );
                }

                const user = await response.json();

                // Iniciar sesión automáticamente tras el registro para mejor experiencia
                const loginResp = await fetch('/api/users/login', {
                    method: 'POST',
                    headers: csrfHeaders({ 'Content-Type': 'application/json' }),
                    body: JSON.stringify({ username, password })
                });

                if (loginResp.ok) {
                    const loggedUser = await loginResp.json();
                    renderAccount(loggedUser);
                    els.registerForm.reset();
                    els.authDialog.close();
                } else {
                    els.registerForm.reset();
                    openLoginModal(user.username);
                    els.loginStatus.textContent =
                        `Cuenta «${user.username}» creada. Inicia sesión para continuar.`;
                }

            } catch (error) {
                els.authStatus.textContent = error.message;
            } finally {
                els.registerSubmit.disabled = false;
            }
        });

        els.loginForm.addEventListener('submit', async event => {
            event.preventDefault();

            const username = els.loginUsername.value.trim();
            const password = els.loginPassword.value;

            els.loginSubmit.disabled = true;
            els.loginStatus.textContent = 'Iniciando sesión…';

            try {
                const response = await fetch('/api/users/login', {
                    method: 'POST',
                    headers: csrfHeaders({
                        'Content-Type': 'application/json'
                    }),
                    body: JSON.stringify({
                        username,
                        password
                    })
                });

                if (!response.ok) {
                    const error = await response.json().catch(() => null);

                    throw new Error(
                        error?.detail || error?.message || 'Usuario o contraseña incorrectos.'
                    );
                }

                const user = await response.json();

                renderAccount(user);

                els.loginStatus.textContent =
                    `¡Bienvenido, ${user.username}!`;

                els.authDialog.close();

            } catch (error) {
                els.loginStatus.textContent = error.message;
            } finally {
                els.loginSubmit.disabled = false;
            }
        });

        els.logoutButton.addEventListener('click', async () => {
            try {
                const response = await fetch('/api/users/logout', {
                    method: 'POST',
                    headers: csrfHeaders()
                });

                if (!response.ok) {
                    throw new Error('No se pudo cerrar la sesión.');
                }

                renderAccount(null);

            } catch (error) {
                console.error('Error al cerrar sesión:', error);
                alert('No se pudo cerrar la sesión. Inténtalo de nuevo.');
            }
        });
    }


    /* ---------- Filtros y carga de Mi catálogo ---------- */
    let latestRequest = 0;
    let catalogDebounce = null;

    function buildCatalogUrl() {
        const params = new URLSearchParams();
        if (state.catalogQuery.trim()) params.set('q', state.catalogQuery.trim());
        if (state.catalogFormat) params.set('format', state.catalogFormat);
        if (state.catalogStatus) params.set('status', state.catalogStatus);
        const qs = params.toString();
        return qs ? `${API_URL}?${qs}` : API_URL;
    }

    function clearCatalogFilters() {
        state.catalogQuery = '';
        state.catalogFormat = '';
        state.catalogStatus = '';
        if (els.catalogQuery) els.catalogQuery.value = '';
        if (els.catalogFormat) els.catalogFormat.value = '';
        if (els.catalogStatus) els.catalogStatus.value = '';
        updateClearFiltersButton();
        void load(false);
    }

    function setupCatalogFilters() {
        if (!els.catalogFilterForm) return;

        els.catalogFilterForm.addEventListener('submit', event => {
            event.preventDefault();
            clearTimeout(catalogDebounce);
            state.catalogQuery = els.catalogQuery.value;
            void load(false);
        });

        els.catalogQuery.addEventListener('input', () => {
            state.catalogQuery = els.catalogQuery.value;
            updateClearFiltersButton();
            clearTimeout(catalogDebounce);
            catalogDebounce = setTimeout(() => void load(false), 250);
        });

        els.catalogFormat.addEventListener('change', () => {
            state.catalogFormat = els.catalogFormat.value;
            updateClearFiltersButton();
            void load(false);
        });

        els.catalogStatus.addEventListener('change', () => {
            state.catalogStatus = els.catalogStatus.value;
            updateClearFiltersButton();
            void load(false);
        });

        els.catalogClear.addEventListener('click', clearCatalogFilters);

        window.addEventListener('catalog:imported', event => {
            void load(false);
            if (event.detail?.id) {
                const section = document.getElementById('mi-catalogo');
                if (section) section.scrollIntoView({ behavior: 'smooth' });
            }
        });
    }

    async function load(withMinDelay = true) {
        const requestId = ++latestRequest;

        showSkeletons();

        try {
            const tasks = [
                fetch(buildCatalogUrl(), {
                    headers: { Accept: 'application/json' }
                })
            ];
            if (withMinDelay) {
                tasks.push(new Promise(resolve => setTimeout(resolve, MIN_SKELETON_MS)));
            }
            const [response] = await Promise.all(tasks);

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }

            const books = await response.json();

            if (requestId !== latestRequest) return;

            state.books = books;
            render();
        } catch (error) {
            if (requestId !== latestRequest) return;

            console.error('Error al cargar el catálogo:', error);
            els.content.setAttribute('aria-busy', 'false');
            els.summary.textContent = 'No se pudo cargar el catálogo guardado.';
            els.content.replaceChildren(el('p', { text: 'Puedes seguir buscando en Descubrir nuevas lecturas.' }));
        }
    }
    setupDetail();
    setupAuth();
    setupCatalogFilters();

    loadCurrentUser();
    load();
    route();

})();
