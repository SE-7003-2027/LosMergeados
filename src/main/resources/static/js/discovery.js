/* Descubrimiento integrado en la interfaz original. Los datos remotos se insertan como texto. */
(() => {
  'use strict';
  const aliases = {detail:'explore-detail', 'detail-close':'explore-detail-close', 'detail-body':'explore-detail-body'};
  const $ = id => document.getElementById(aliases[id] || id);
  let user = null, page = 1, query = '', kind = 'ALL', generation = 0;
  let searchRequest = 0, recRequest = 0, detailRequest = 0, historyPage = 1;
  let currentWork = null, editionPage = 1;
  const typeNames = {BOOK:'Libro',COMIC:'Cómic',MANGA:'Manga',UNKNOWN:'Tipo por confirmar'};
  const stockNames = {ONLINE_IN_STOCK:'La tienda indica: disponible en línea',ONLINE_OUT_OF_STOCK:'La tienda indica: agotado en línea',PREORDER:'Preventa',PICKUP_AVAILABLE:'La tienda permite recogerlo; elige sucursal para confirmar',UNCONFIRMED:'Disponibilidad por confirmar'};
  const matchNames = {ISBN_CONFIRMED:'ISBN confirmado · misma edición',OTHER_EDITION:'Otro ISBN · edición diferente',EDITION_UNCONFIRMED:'Edición por confirmar'};

  function node(tag, text, cls) {
    const element = document.createElement(tag);
    if (text !== undefined && text !== null) element.textContent = text;
    if (cls) element.className = cls;
    return element;
  }
  function button(text, action, cls = 'btn btn-secondary') {
    const b = node('button',text,cls); b.type = 'button'; b.addEventListener('click',action); return b;
  }
  function link(text, href) {
    const a = node('a',text); a.href = href; a.target = '_blank'; a.rel = 'noopener noreferrer'; return a;
  }
  function headers() {
    const token = document.cookie.split('; ').find(s => s.startsWith('XSRF-TOKEN='));
    return {'Content-Type':'application/json', ...(token ? {'X-XSRF-TOKEN':decodeURIComponent(token.substring(11))} : {})};
  }
  async function api(url, method = 'GET', body) {
    const response = await fetch(url, {method, headers:headers(), credentials:'same-origin',
      ...(body === undefined ? {} : {body:JSON.stringify(body)})});
    if (!response.ok) {
      const error = await response.json().catch(() => ({}));
      throw new Error(error.detail || error.message || (response.status === 401 ? 'Inicia sesión para continuar.' : 'No se pudo completar la consulta.'));
    }
    const text = await response.text(); return text ? JSON.parse(text) : null;
  }
  function timestamp(at) { return at ? new Date(at).toLocaleString('es-MX') : 'sin consulta confirmada'; }
  function formatLabel(value) {
    const raw = (value || '').trim();
    const key = raw.toLowerCase().replace(/[\s_-]+/g,'');
    const labels = {
      hardcover:'Pasta dura · físico', hardback:'Pasta dura · físico',
      paperback:'Pasta blanda · físico', pocketbook:'Bolsillo · físico',
      pastadura:'Pasta dura · físico', pastablanda:'Pasta blanda · físico',
      tapadura:'Tapa dura · físico', tapablanda:'Tapa blanda · físico',
      ebook:'Libro electrónico · digital', kindle:'Kindle · digital',
      epub:'EPUB · digital', pdf:'PDF · digital', digital:'Digital'
    };
    return labels[key] || raw || 'Formato por confirmar';
  }
  function notices(target, messages) { for (const message of [...new Set(messages || [])]) target.append(node('p',message,'notice')); }

  function card(work, reasons) {
    const article = node('article',null,'card discovery-card');
    article.dataset.format = work.type;
    const cover = button('',() => openWork(work.id),'cover-button'); cover.setAttribute('aria-label','Ver ' + work.title);
    if (work.coverUrl && /^https:\/\/covers\.openlibrary\.org\//.test(work.coverUrl)) {
      const image = node('img'); image.src = work.coverUrl; image.alt = 'Portada de ' + work.title; image.loading = 'lazy';
      image.addEventListener('error',() => cover.replaceChildren(node('span',work.title,'cover-placeholder')),{once:true}); cover.append(image);
    } else cover.append(node('span',work.title,'cover-placeholder'));
    const heading = node('h3',null,'card-title'); heading.append(button(work.title,() => openWork(work.id),'title-button'));
    const badge = node('span',typeNames[work.type] || work.type,'badge'); badge.dataset.format = work.type;
    article.append(cover,heading,node('p',work.authors.join(', ') || 'Autor por confirmar','card-author'),badge);
    if (reasons?.length) article.append(node('p',reasons[0],'reason'));
    return article;
  }

  async function loadSearch() {
    const request = ++searchRequest;
    $('results').setAttribute('aria-busy','true'); $('search-status').textContent = 'Consultando el catálogo y Open Library…';
    $('prev').disabled = $('next').disabled = true;
    try {
      const result = await api('/api/explore?' + new URLSearchParams({q:query,type:kind,page}));
      if (request !== searchRequest) return;
      $('results').replaceChildren(...result.items.map(w => card(w)));
      $('search-status').textContent = result.items.length ? `${result.items.length} lecturas en esta página · ${result.cached ? 'Datos guardados' : 'Consulta'}: ${timestamp(result.observedAt)}` : result.partial ? 'La fuente externa no respondió. Intenta de nuevo; no podemos confirmar que no existan resultados.' : 'No encontramos resultados para esta búsqueda. Prueba con el título original, el autor u otro tema.';
      notices($('results'),result.notices);
      $('page-label').textContent = `Página ${page}`; $('prev').disabled = page === 1; $('next').disabled = !result.hasMore || page >= 100;
    } catch (e) { if (request === searchRequest) { $('results').replaceChildren(); $('search-status').textContent = e.message; } }
    finally { if (request === searchRequest) $('results').setAttribute('aria-busy','false'); }
  }

  async function record(workId, text = query) {
    if (!user || !text.trim()) return;
    try { await api('/api/me/history','POST',{eventKey:crypto.randomUUID(),query:text,workId:workId || null}); }
    catch (_) { $('history-status').textContent = 'La búsqueda funciona, pero no pudimos guardar esta acción en tu historial.'; }
  }

  async function loadRecommendations() {
    const request = ++recRequest, session = generation;
    $('recommendations').setAttribute('aria-busy','true'); $('rec-status').textContent = 'Buscando nuevas ideas para ti…';
    try {
      const result = await api('/api/explore/recommendations');
      if (session !== generation || request !== recRequest) return;
      $('rec-heading').textContent = result.mode === 'PERSONAL' ? 'Inspirado en tus búsquedas' : 'Para descubrir';
      $('rec-status').textContent = result.mode === 'PERSONAL' ? 'Sugerencias relacionadas con tus intereses, con espacio para descubrir algo diferente.' : user ? 'Abre las obras que te interesen. Con tus búsquedas iremos afinando las sugerencias.' : 'Exploración general. Inicia sesión para recibir sugerencias según tus búsquedas.';
      $('recommendations').replaceChildren(...result.items.map(s => card(s.work,s.reasons)));
      if (!result.items.length) $('rec-status').textContent = 'Aún no hay sugerencias disponibles. Puedes seguir buscando en el catálogo.';
      notices($('recommendations'),result.notices);
    } catch (e) { if (session === generation && request === recRequest) { $('recommendations').replaceChildren(); $('rec-status').textContent = e.message; } }
    finally { if (session === generation && request === recRequest) $('recommendations').setAttribute('aria-busy','false'); }
  }

  async function loadHistory(append = false) {
    if (!user) return;
    const session = generation;
    try {
      const result = await api('/api/me/history?page=' + historyPage);
      if (session !== generation) return;
      $('history-enabled').checked = result.enabled;
      $('history-status').textContent = result.enabled ? 'Solo tú puedes ver estas búsquedas. Se conservan hasta 90 días y un máximo de 200 acciones.' : 'Historial desactivado. Tus búsquedas no se guardan ni se usan para personalizar.';
      const items = result.items.map(item => {
        const li = node('li'); li.append(button(item.query + (item.workId ? ' · obra abierta' : ''),() => {
          $('query').value = item.query; $('search-form').requestSubmit();
        })); li.title = timestamp(item.createdAt); return li;
      });
      if (!append) $('history-list').replaceChildren(); $('history-list').append(...items);
      $('history-more').hidden = !result.hasMore;
    } catch (e) { if (session === generation) $('history-status').textContent = e.message; }
  }

  function buildCatalogImportSection(work) {
    const box = node('section',null,'catalog-import-box');
    box.append(node('h3','Guardar en Mi catálogo'));

    if (String(work.id).startsWith('local:')) {
      const localId = String(work.id).substring('local:'.length);
      const msg = node('p','Esta obra ya forma parte de tu catálogo guardado.');
      const openBtn = button('Abrir ficha en Mi catálogo',() => {
        $('detail').close();
        location.hash = `#obra/${encodeURIComponent(localId)}`;
      },'btn btn-secondary');
      box.append(msg,openBtn);
      return box;
    }

    if (!user) {
      const hint = node('p',null,'import-hint');
      const loginBtn = button('Inicia sesión',() => {
        $('detail').close();
        window.dispatchEvent(new CustomEvent('catalog:open-login'));
      },'link-button');
      hint.append(loginBtn,document.createTextNode(' para guardar esta obra en Mi catálogo, organizarla por estatus y valorarla.'));
      box.append(hint);
      return box;
    }

    const desc = node('p','Guárdala en el catálogo local asignándole formato y estatus de publicación para poder valorarla y ver recomendaciones similares.');
    const row = node('div',null,'import-controls');

    const formatLabel = node('label',null,'field');
    formatLabel.append(node('span','Formato','field-label'));
    const formatSelect = node('select');
    for (const [val,txt] of [['BOOK','Libro'],['COMIC','Cómic'],['MANGA','Manga']]) {
      const opt = node('option',txt); opt.value = val;
      if (val === (work.type === 'COMIC' || work.type === 'MANGA' ? work.type : 'BOOK')) opt.selected = true;
      formatSelect.append(opt);
    }
    formatLabel.append(formatSelect);

    const statusLabel = node('label',null,'field');
    statusLabel.append(node('span','Estatus','field-label'));
    const statusSelect = node('select');
    for (const [val,txt] of [['COMPLETED','Finalizado'],['ONGOING','En publicación'],['HIATUS','En pausa'],['CANCELLED','Cancelado']]) {
      const opt = node('option',txt); opt.value = val; statusSelect.append(opt);
    }
    statusLabel.append(statusSelect);

    const saveBtn = node('button','Guardar en Mi catálogo','btn');
    saveBtn.type = 'button';
    const feedback = node('p','','external-status');

    saveBtn.addEventListener('click',async () => {
      saveBtn.disabled = true;
      feedback.textContent = 'Guardando en Mi catálogo…';
      try {
        const imported = await api('/api/books/import','POST',{
          book:{
            sourceId:work.id,
            title:work.title,
            authors:work.authors || [],
            subjects:work.subjects || [],
            firstPublishYear:null,
            coverUrl:work.coverUrl || null,
            sourceUrl:work.sourceUrl || null
          },
          format:formatSelect.value,
          status:statusSelect.value
        });
        saveBtn.textContent = 'Guardada en Mi catálogo ✓';
        feedback.textContent = `«${imported.title}» ya está en Mi catálogo.`;
        const viewLocalBtn = button('Abrir ficha y valorar →',() => {
          $('detail').close();
          location.hash = `#obra/${encodeURIComponent(imported.id)}`;
        },'btn btn-secondary');
        viewLocalBtn.style.marginTop = '8px';
        box.append(viewLocalBtn);
        window.dispatchEvent(new CustomEvent('catalog:imported',{detail:{id:imported.id,scroll:false}}));
      } catch (err) {
        feedback.textContent = err.message;
        saveBtn.disabled = false;
      }
    });

    row.append(formatLabel,statusLabel,saveBtn);
    box.append(desc,row,feedback);
    return box;
  }

  async function openWork(id) {
    const request = ++detailRequest;
    $('detail-body').replaceChildren(node('h2','Cargando obra…')); if (!$('detail').open) $('detail').showModal();
    try {
      const work = await api('/api/explore/works/' + encodeURIComponent(id));
      if (request !== detailRequest || !$('detail').open) return;
      currentWork = work; editionPage = 1;
      const top = node('div',null,'detail-top'), info = node('div');
      const title = node('h2',work.title,'detail-title'); title.id = 'explore-detail-title';
      $('detail').dataset.format = work.type;
      info.append(node('p',work.source,'eyebrow'),title,node('p',work.authors.join(', ') || 'Autor por confirmar'));
      if (work.sourceUrl) info.append(link('Ver ficha bibliográfica ↗',work.sourceUrl));
      top.append(info);
      const importBox = buildCatalogImportSection(work);
      const editions = node('div'); editions.id = 'editions'; editions.append(node('p','Consultando ediciones e ISBN…'));
      const editionMore = button('Ver más ediciones',() => { editionPage++; loadEditions(work.id,true,request); }); editionMore.id = 'edition-more'; editionMore.hidden = true;
      const offerSection = node('section'); const offerTitle = node('h3','Dónde conseguirlo','offers-header');
      const intro = node('p','Consultamos El Péndulo, Gandhi, Liverpool, Sanborns, Porrúa y Panini. Elige el ISBN para comprobar si cada ficha corresponde a esa edición. Cada tienda informa distinto: algunas muestran sucursales y otras requieren que elijas una tienda en su página. La disponibilidad puede cambiar y no se reserva el libro.');
      const form = node('form',null,'isbn-form'); const input = node('input'); input.placeholder = 'ISBN-10 o ISBN-13 de la edición'; input.setAttribute('aria-label','ISBN de la edición'); input.maxLength = 30;
      const submit = node('button','Consultar ISBN','btn'); submit.type = 'submit';
      form.append(input,submit); form.addEventListener('submit',e => { e.preventDefault(); loadOffers(work.id,input.value,request); });
      const offers = node('div'); offers.id = 'offers';
      offerSection.append(offerTitle,intro,form,offerTrigger(button('Buscar fichas por título (edición por confirmar)',() => loadOffers(work.id,'',request))),offers);
      $('detail-body').replaceChildren(top,importBox,node('h3','Ediciones de esta obra'),editions,editionMore,offerSection);
      void loadEditions(work.id,false,request);
      await record(work.id,query || work.title);
      if (user) { historyPage = 1; void loadHistory(); void loadRecommendations(); }
    } catch (e) { if (request === detailRequest) $('detail-body').replaceChildren(node('p',e.message)); }
  }

  async function loadEditions(id,append,request) {
    const more = $('edition-more'); if (more) more.disabled = true;
    try {
      const result = await api(`/api/explore/works/${encodeURIComponent(id)}/editions?page=${editionPage}`);
      if (request !== detailRequest || !$('detail').open) return;
      const target = $('editions'); if (!append) target.replaceChildren();
      if (!append && !result.items.length) target.append(node('p','No hay ediciones verificables en esta página. Puedes consultar la ficha bibliográfica o buscar fichas de la tienda por título.'));
      notices(target,result.notices);
      const languages = {spa:'Español',eng:'Inglés',fre:'Francés',jpn:'Japonés'};
      for (const e of [...result.items].sort((a,b) => Number(b.languages.includes('spa')) - Number(a.languages.includes('spa')))) {
        const box = node('article',null,'edition'); box.append(node('strong',e.title),node('p',`${e.publishers.join(', ') || 'Editorial por confirmar'} · ${e.published || 'Fecha por confirmar'}`),node('p',`${formatLabel(e.format)} · ${e.languages.map(l => languages[l] || l).join(', ') || 'Idioma por confirmar'}`));
        box.append(link('Ficha de esta edición ↗',e.sourceUrl));
        if (!e.isbns.length) box.append(node('p','Esta edición no aporta un ISBN válido.'));
        for (const isbn of e.isbns.slice(0,3)) box.append(offerTrigger(button('Consultar ' + isbn,() => { const input = $('detail').querySelector('.isbn-form input'); input.value = isbn; loadOffers(id,isbn,request); })));
        target.append(box);
      }
      $('edition-more').hidden = !result.hasMore; $('edition-more').disabled = false;
    } catch (e) { if (request === detailRequest && $('editions')) { $('editions').append(node('p',e.message)); if (more) more.disabled = false; } }
  }

  let offerRequest = 0, offersBusy = false;
  function offerTrigger(b) { b.dataset.offerTrigger = ''; b.disabled = offersBusy; return b; }
  function setOffersBusy(busy) {
    offersBusy = busy;
    for (const control of $('detail').querySelectorAll('.isbn-form input, .isbn-form button, [data-offer-trigger]')) control.disabled = busy;
  }
  async function loadOffers(id,isbn,detailToken) {
    const request = ++offerRequest, target = $('offers'), wanted = (isbn || '').trim();
    target.replaceChildren(node('p',wanted ? `Consultando las tiendas para el ISBN ${wanted}…` : 'Consultando las tiendas por título (edición por confirmar)…'));
    target.setAttribute('aria-busy','true'); setOffersBusy(true);
    target.scrollIntoView({behavior:'smooth',block:'start'});
    const slow = setTimeout(() => { if (request === offerRequest) target.append(node('p','Esto puede tardar; cada tienda se consulta con pausas.','notice')); },5000);
    try {
      const result = await api(`/api/explore/works/${encodeURIComponent(id)}/offers?` + new URLSearchParams({isbn}));
      if (request !== offerRequest || detailToken !== detailRequest || !$('detail').open) return;
      target.replaceChildren();
      for (const store of result.stores) {
        const section = node('section',null,'store-result');
        section.append(node('h4',store.source),node('p',`${store.cached ? 'Copia guardada' : 'Consulta'}: ${timestamp(store.observedAt)}`));
        if (store.status === 'STALE') section.append(node('p','Copia anterior. La disponibilidad y las sucursales pueden haber cambiado; confirma en la tienda.','notice'));
        notices(section,store.notices);
        if (!store.items.length) section.append(node('p',store.status === 'SOURCE_UNAVAILABLE'
          ? 'No pudimos consultar esta tienda; no significa que el libro esté agotado.'
          : 'No encontramos una ficha verificable. No significa que el libro esté agotado.'));
        for (const offer of store.items) {
          const box = node('article',null,'offer'); box.append(node('strong',offer.title),node('p',matchNames[offer.match],'tag'),node('p',`ISBN: ${offer.isbn || 'por confirmar'} · ${formatLabel(offer.format)}`),node('p',stockNames[offer.status] || 'Disponibilidad por confirmar'));
          if (offer.price) box.append(node('p',`Precio publicado: ${offer.price} ${offer.currency}`));
          box.append(link(`Abrir ficha en ${store.source} ↗`,offer.url));
          if (offer.branches.length) {
            box.append(node('p',`Existencias por sucursal que publica ${store.source}:`));
            const list = node('ul',null,'branches'); for (const b of offer.branches) {
              const text = b.status === 'IN_STOCK' ? `${store.source} indica existencias` : b.status === 'OUT_OF_STOCK' ? `${store.source} indica sin existencias` : `${store.source} no lo confirma`;
              const li = node('li',null,b.status === 'OUT_OF_STOCK' ? 'out' : ''); li.append(link(`${b.name} · ${text} ↗`,b.locationUrl)); list.append(li);
            } box.append(list);
          }
          section.append(box);
        }
        target.append(section);
      }
      target.scrollIntoView({behavior:'smooth',block:'start'});
    } catch (e) { if (request === offerRequest && detailToken === detailRequest) { target.replaceChildren(node('p',e.message)); target.scrollIntoView({behavior:'smooth',block:'start'}); } }
    finally { clearTimeout(slow); target.setAttribute('aria-busy','false'); if (request === offerRequest) setOffersBusy(false); }
  }

  function setUser(next) {
    if (user?.username !== next?.username) {
      generation++; recRequest++; $('recommendations').replaceChildren(); $('history-list').replaceChildren();
      $('history-status').textContent = ''; $('rec-heading').textContent = 'Para descubrir';
    }
    user = next; $('history-section').hidden = !user;
  }
  async function session() {
    try { const response = await fetch('/api/users/me',{cache:'no-store'}); setUser(response.ok ? await response.json() : null); }
    catch (_) { setUser(null); }
  }
  $('search-form').addEventListener('submit',async e => {
    e.preventDefault(); query = $('query').value.trim(); page = 1;
    void loadSearch(); await record(null); if (user) { historyPage = 1; void loadHistory(); } void loadRecommendations();
  });
  $('type').addEventListener('change',() => { kind = $('type').value; page = 1; loadSearch(); });
  $('prev').addEventListener('click',() => { page--; loadSearch(); }); $('next').addEventListener('click',() => { page++; loadSearch(); });
  $('refresh-recs').addEventListener('click',loadRecommendations);
  $('detail-close').addEventListener('click',() => $('detail').close()); $('detail').addEventListener('close',() => { detailRequest++; offerRequest++; setOffersBusy(false); currentWork = null; });
  $('detail').addEventListener('click',e => { if (e.target === $('detail')) $('detail').close(); });
  window.addEventListener('catalog:account', event => {
    setUser(event.detail); historyPage = 1;
    if (user) void loadHistory();
    void loadRecommendations();
  });
  window.addEventListener('catalog:discover', event => {
    $('query').value = event.detail || '';
    $('search-form').requestSubmit();
    $('explorar').scrollIntoView({behavior:'smooth'});
  });
  $('clear-history').addEventListener('click',async () => {
    $('clear-history').disabled = true;
    try { await api('/api/me/history','DELETE'); historyPage = 1; $('recommendations').replaceChildren(); recRequest++; await loadHistory(); await loadRecommendations(); }
    catch (e) { $('history-status').textContent = e.message; }
    finally { $('clear-history').disabled = false; }
  });
  $('history-enabled').addEventListener('change',async () => {
    $('history-enabled').disabled = true;
    try { await api('/api/me/history/preference','PUT',{enabled:$('history-enabled').checked}); recRequest++; $('recommendations').replaceChildren(); await loadHistory(); await loadRecommendations(); }
    catch (e) { $('history-status').textContent = e.message; }
    finally { $('history-enabled').disabled = false; }
  });
  $('history-more').addEventListener('click',() => { historyPage++; loadHistory(true); });
  window.addEventListener('focus',async () => { const previous = user?.username; await session(); if (previous !== user?.username) { historyPage = 1; void loadHistory(); void loadRecommendations(); } });
  (async () => { await session(); void loadSearch(); void loadRecommendations(); if (user) void loadHistory(); })();
})();
