// src/main/resources/static/js/tournament-details.js

document.addEventListener('DOMContentLoaded', function() {
    'use strict';

    console.log('✅ Tournament details JS loaded');
    console.log('Tournament data:', window.tournament);

    // ===== БУРГЕР-МЕНЮ =====
    const navbarToggler = document.getElementById('navbarToggler');
    const navbarNav = document.getElementById('navbarNav');

    if (navbarToggler && navbarNav) {
        console.log('✅ Tournament details: найдены элементы меню');

        const newToggler = navbarToggler.cloneNode(true);
        navbarToggler.parentNode.replaceChild(newToggler, navbarToggler);

        newToggler.addEventListener('click', function(e) {
            e.preventDefault();
            e.stopPropagation();
            navbarNav.classList.toggle('show');
        });

        navbarNav.querySelectorAll('a').forEach(link => {
            link.addEventListener('click', () => {
                navbarNav.classList.remove('show');
            });
        });

        document.addEventListener('click', (e) => {
            if (navbarNav.classList.contains('show') &&
                !navbarNav.contains(e.target) &&
                !newToggler.contains(e.target)) {
                navbarNav.classList.remove('show');
            }
        });
    }

    // ===== МОДАЛЬНОЕ ОКНО ДЛЯ ПАРНЫХ ТУРНИРОВ =====
    const partnerModal = document.getElementById('partnerModal');
    const modalClose = document.querySelectorAll('[data-dismiss="modal"]');
    const submitPartnerBtn = document.getElementById('submitPartnerBtn');
    const partnerForm = document.getElementById('partnerForm');
    const partnerInfoMessage = document.getElementById('partnerInfoMessage');
    const infoMessageText = document.getElementById('infoMessageText');

    // Функция для проверки, является ли турнир парным
    function isDoubleTournament() {
        if (!window.tournament) {
            console.error('❌ Tournament data not found!');
            return false;
        }

        const modalidad = window.tournament.modalidad;
        console.log('Tournament modalidad:', modalidad);

        const isDouble = modalidad === 'DOBLES' ||
            modalidad === 'Dobles' ||
            modalidad === 'dobles';

        console.log('Is double tournament?', isDouble);
        return isDouble;
    }

    // Закрытие модального окна — закрываем то окно, внутри которого нажата кнопка,
    // а не всегда partnerModal.
    if (modalClose) {
        modalClose.forEach(btn => {
            btn.addEventListener('click', () => {
                const modal = btn.closest('.modal');
                if (modal === partnerModal) {
                    closeModal();
                } else if (modal) {
                    if (modal.dataset.reloadAfterClose === 'true') {
                        window.location.reload();
                        return;
                    }
                    modal.classList.remove('show');
                    modal.style.removeProperty('display');
                }
            });
        });
    }

    window.addEventListener('click', (e) => {
        if (e.target === partnerModal) {
            closeModal();
        }
    });

    function closeModal() {
        if (partnerModal) {
            partnerModal.classList.remove('show');
            if (partnerForm) partnerForm.reset();
            clearSelectedPartner();
            hideInfoMessage();
            document.querySelectorAll('.form-control').forEach(input => {
                input.classList.remove('is-invalid');
            });
            setRegistrationMode('WITH_PARTNER');
        }
    }

    // ===== РЕЖИМЫ РЕГИСТРАЦИИ =====
    window.setRegistrationMode = function(mode) {
        document.getElementById('registrationMode').value = mode;

        const withPartnerSection = document.getElementById('withPartnerSection');
        const searchSection      = document.getElementById('searchSection');
        const addLaterSection    = document.getElementById('addLaterSection');
        const submitBtnText      = document.getElementById('submitPartnerBtnText');
        const modeWithPartner    = document.getElementById('modeWithPartner');
        const modeSearch         = document.getElementById('modeSearch');
        const modeLater          = document.getElementById('modeLater');

        [modeWithPartner, modeSearch, modeLater].forEach(b => b && b.classList.remove('mode-btn--active'));

        if (mode === 'WITH_PARTNER') {
            withPartnerSection && (withPartnerSection.style.display = '');
            searchSection      && (searchSection.style.display      = 'none');
            addLaterSection    && (addLaterSection.style.display     = 'none');
            if (submitBtnText) submitBtnText.textContent = t('details.mode.register_pair');
            modeWithPartner && modeWithPartner.classList.add('mode-btn--active');
        } else if (mode === 'SEARCH') {
            withPartnerSection && (withPartnerSection.style.display = 'none');
            searchSection      && (searchSection.style.display      = '');
            addLaterSection    && (addLaterSection.style.display     = 'none');
            if (submitBtnText) submitBtnText.textContent = t('details.mode.search');
            modeSearch && modeSearch.classList.add('mode-btn--active');
        } else if (mode === 'ADD_LATER') {
            withPartnerSection && (withPartnerSection.style.display = 'none');
            searchSection      && (searchSection.style.display      = 'none');
            addLaterSection    && (addLaterSection.style.display     = '');
            if (submitBtnText) submitBtnText.textContent = t('details.mode.later');
            modeLater && modeLater.classList.add('mode-btn--active');
        }
    };

    // ===== ПОИСК ПАРТНЁРА =====
    const partnerSearch = document.getElementById('partnerSearch');
    const partnerSearchResults = document.getElementById('partnerSearchResults');
    const selectedPartnerCard = document.getElementById('selectedPartnerCard');
    const selectedPartnerIdInput = document.getElementById('selectedPartnerId');
    const clearPartnerBtn = document.getElementById('clearPartnerBtn');

    let searchDebounceTimer = null;

    const manualFields = document.getElementById('manualPartnerFields');

    // Подсказки существующих игроков во время ручного ввода партнёра — поиск
    // независимо по каждому из четырёх полей (имя/фамилия/телефон/Telegram), результаты
    // объединяются по id. Email/телефон найденных игроков не показываются (приватность).
    const manualSuggestions     = document.getElementById('manualPartnerSuggestions');
    const manualSuggestionsList = document.getElementById('manualPartnerSuggestionsList');
    const manualSuggestResults  = { firstName: [], lastName: [], phone: [], telegram: [] };
    let manualSuggestDebounceTimer = null;
    // Сбой самого запроса подсказок — отличается от «нет совпадений», чтобы не
    // создавать ложное впечатление, что совпадений действительно нет.
    let manualSearchHasError = false;
    // Поле, в которое сейчас вводит пользователь — подсказки позиционируются
    // рядом с ним (а не одним блоком под всеми полями), чтобы не уходить за экран на мобильном.
    let manualActiveInput = null;

    // На iOS Safari внутри модалки с position:fixed window.innerHeight НЕ
    // уменьшается, когда появляется клавиатура (известная особенность WebKit) — расчёт
    // "места снизу" по window.innerHeight считает доступной область, которую реально
    // перекрывает клавиатура, и позиционирует подсказки вне видимой части экрана. Поля
    // ручного ввода (partnerFirstName/Last/Phone/Telegram) расположены ниже в форме, чем основной
    // поиск (partnerSearch), поэтому там это особенно заметно. window.visualViewport.height
    // отражает реально видимую область (учитывает клавиатуру) и поддерживается iOS Safari.
    function viewportHeight() {
        return (window.visualViewport && window.visualViewport.height) || window.innerHeight;
    }

    // Общая логика позиционирования для partnerSearchResults и manualPartnerSuggestions.
    // Выбирает сторону (вниз/вверх от активного поля) и ограничивает max-height списка
    // реально доступным местом в выбранную сторону — иначе список мог бы отрендериться
    // выше статичного max-height из разметки и выйти за границу видимой области экрана
    // (на iPhone при открытой клавиатуре, когда свободного места и сверху, и снизу от поля
    // меньше статичного предела).
    function positionFloatingList(anchorEl, listEl, maxHeightCap) {
        const rect = anchorEl.getBoundingClientRect();
        const gap = 4;
        const vh = viewportHeight();
        const spaceBelow = vh - rect.bottom - gap;
        const spaceAbove = rect.top - gap;
        const naturalHeight = listEl.scrollHeight;

        listEl.style.width = rect.width + 'px';
        listEl.style.left  = rect.left + 'px';
        // padding/border самого списка (строка padding:.5rem 0 в разметке) входят в его
        // реальную отрендеренную высоту сверх max-height при стандартном content-box —
        // border-box делает max-height границей итоговой высоты блока целиком, иначе
        // доступное место считается верно, а список всё равно вылезает за экран на
        // величину своих padding/border.
        listEl.style.boxSizing = 'border-box';

        const openBelow = spaceBelow >= Math.min(maxHeightCap, naturalHeight) || spaceBelow >= spaceAbove;
        const availableSpace = openBelow ? spaceBelow : spaceAbove;

        if (openBelow) {
            listEl.style.top    = (rect.bottom + gap) + 'px';
            listEl.style.bottom = 'auto';
        } else {
            listEl.style.top    = 'auto';
            listEl.style.bottom = (vh - rect.top + gap) + 'px';
        }
        listEl.style.maxHeight = Math.max(0, Math.min(maxHeightCap, availableSpace)) + 'px';
    }

    function clearSelectedPartner() {
        if (selectedPartnerIdInput) selectedPartnerIdInput.value = '';
        if (selectedPartnerCard) selectedPartnerCard.style.display = 'none';
        if (partnerSearch) partnerSearch.value = '';
        if (partnerSearchResults) partnerSearchResults.style.display = 'none';
        if (manualFields) manualFields.style.display = '';
        clearManualSuggestions();
    }

    function clearManualSuggestions() {
        manualSuggestResults.firstName = [];
        manualSuggestResults.lastName  = [];
        manualSuggestResults.phone     = [];
        manualSuggestResults.telegram  = [];
        manualSearchHasError = false;
        if (manualSuggestionsList) manualSuggestionsList.innerHTML = '';
        if (manualSuggestions) manualSuggestions.style.display = 'none';
    }

    // Статичный max-height из разметки (tournament-details.html) — верхняя
    // граница, за пределы которой список не рендерится даже при достатке места;
    // positionFloatingList дополнительно ограничивает его доступным местом.
    const MANUAL_SUGGESTIONS_MAX_HEIGHT = 220;

    // Вызывать после того, как содержимое уже отрендерено и блок видим (display:block) —
    // иначе scrollHeight всегда 0 и расчёт свободного места бессмысленен.
    function positionManualDropdown() {
        if (!manualSuggestions || !manualActiveInput) return;
        positionFloatingList(manualActiveInput, manualSuggestions, MANUAL_SUGGESTIONS_MAX_HEIGHT);
    }

    function renderManualSuggestions() {
        if (!manualSuggestions || !manualSuggestionsList) return;
        const byId = new Map();
        [...manualSuggestResults.firstName, ...manualSuggestResults.lastName,
         ...manualSuggestResults.phone, ...manualSuggestResults.telegram]
            .forEach(p => byId.set(p.id, p));
        const players = [...byId.values()];

        manualSuggestionsList.innerHTML = '';
        if (manualSearchHasError) {
            const li = document.createElement('li');
            li.style.cssText = 'padding:.6rem 1rem; color:#A13F31; font-size:.9rem;';
            li.textContent = t('details.search.error');
            manualSuggestionsList.appendChild(li);
            manualSuggestions.style.display = 'block';
            positionManualDropdown();
            return;
        }
        if (!players.length) {
            manualSuggestions.style.display = 'none';
            return;
        }
        players.forEach(p => {
            const li = document.createElement('li');
            li.style.cssText = 'padding:.6rem 1rem; cursor:pointer; border-bottom:1px solid #f3f4f6;';
            const name = document.createElement('div');
            name.style.fontWeight = '500';
            name.textContent = p.nombreCompleto;
            li.appendChild(name);
            if (p.nivelJugador || p.playingSide) {
                const level = document.createElement('div');
                level.style.cssText = 'font-size:.82rem; color:#6b7280;';
                level.textContent = window.PadelPlayingSide?.format(p.nivelJugador, p.playingSide) ?? p.nivelJugador;
                li.appendChild(level);
            }
            li.addEventListener('click', () => selectPartner(p));
            li.addEventListener('mouseover', () => { li.style.background = '#f9fafb'; });
            li.addEventListener('mouseout', () => { li.style.background = ''; });
            manualSuggestionsList.appendChild(li);
        });
        manualSuggestions.style.display = 'block';
        positionManualDropdown();
    }

    async function searchManualField(field, query) {
        const tournamentId = document.getElementById('modalTournamentId').value;
        try {
            const res = await fetch(
                `/api/players/search?query=${encodeURIComponent(query)}&tournamentId=${tournamentId}`
            );
            if (!res.ok) { manualSearchHasError = true; manualSuggestResults[field] = []; renderManualSuggestions(); return; }
            manualSuggestResults[field] = await res.json();
            manualSearchHasError = false;
        } catch (e) {
            manualSearchHasError = true;
            manualSuggestResults[field] = [];
        }
        renderManualSuggestions();
    }

    function onManualFieldInput(field, value, isPhone) {
        clearTimeout(manualSuggestDebounceTimer);
        const query = value.trim();
        const meetsMinLength = isPhone
            ? query.replace(/\D/g, '').length >= 4
            : query.length >= 2;
        if (!meetsMinLength) {
            manualSuggestResults[field] = [];
            renderManualSuggestions();
            return;
        }
        manualSuggestDebounceTimer = setTimeout(() => searchManualField(field, query), 400);
    }

    // Поля ручного ввода, по каждому из которых ищутся кандидаты (/api/players/search
    // поддерживает поиск и по Telegram).
    const MANUAL_SUGGEST_FIELDS = {
        partnerFirstName: 'firstName',
        partnerLastName:  'lastName',
        partnerPhone:     'phone',
        partnerTelegram:  'telegram'
    };

    Object.entries(MANUAL_SUGGEST_FIELDS).forEach(([id, field]) => {
        const input = document.getElementById(id);
        if (!input) return;
        input.addEventListener('input', () => {
            manualActiveInput = input;
            onManualFieldInput(field, input.value, field === 'phone');
        });
        input.addEventListener('focus', () => {
            manualActiveInput = input;
            if (manualSuggestionsList && manualSuggestionsList.children.length) {
                manualSuggestions.style.display = 'block';
                positionManualDropdown();
            }
        });
    });

    function selectPartner(player) {
        selectedPartnerIdInput.value = player.id;
        document.getElementById('selectedPartnerName').textContent  = player.nombreCompleto;
        document.getElementById('selectedPartnerLevel').textContent = window.PadelPlayingSide ? window.PadelPlayingSide.format(player.nivelJugador, player.playingSide) : (player.nivelJugador || '');
        document.getElementById('partnerFirstName').value = '';
        document.getElementById('partnerLastName').value = '';
        document.getElementById('partnerTelegram').value = '';
        document.getElementById('partnerPhone').value     = '';
        selectedPartnerCard.style.display  = 'flex';
        partnerSearchResults.style.display = 'none';
        partnerSearch.value = '';
        if (manualFields) manualFields.style.display = 'none';
        clearManualSuggestions();
    }

    if (clearPartnerBtn) {
        clearPartnerBtn.addEventListener('click', () => {
            clearSelectedPartner();
            document.getElementById('partnerFirstName').value = '';
            document.getElementById('partnerLastName').value  = '';
            document.getElementById('partnerTelegram').value  = '';
            document.getElementById('partnerPhone').value     = '';
        });
    }

    if (partnerSearch) {
        partnerSearch.addEventListener('input', () => {
            clearTimeout(searchDebounceTimer);
            const query = partnerSearch.value.trim();
            if (query.length < 2) {
                partnerSearchResults.style.display = 'none';
                return;
            }
            searchDebounceTimer = setTimeout(async () => {
                const tournamentId = document.getElementById('modalTournamentId').value;
                try {
                    const res = await fetch(
                        `/api/players/search?query=${encodeURIComponent(query)}&tournamentId=${tournamentId}`
                    );
                    if (!res.ok) { renderSearchResults([], true); return; }
                    const players = await res.json();
                    renderSearchResults(players, false);
                } catch (e) {
                    renderSearchResults([], true);
                }
            }, 300);
        });

        partnerSearch.addEventListener('blur', () => {
            setTimeout(() => { partnerSearchResults.style.display = 'none'; }, 200);
        });

        partnerSearch.addEventListener('focus', () => {
            if (partnerSearchResults.children.length > 0) {
                positionDropdown();
                partnerSearchResults.style.display = 'block';
            }
        });
    }

    // Пересчитываем позицию при скролле модала
    const partnerModalBody = document.querySelector('#partnerModal .modal-body');
    function repositionVisibleDropdowns() {
        if (partnerSearchResults.style.display !== 'none') {
            positionDropdown();
        }
        if (manualSuggestions && manualSuggestions.style.display !== 'none') {
            positionManualDropdown();
        }
    }
    if (partnerModalBody) {
        partnerModalBody.addEventListener('scroll', repositionVisibleDropdowns);
    }
    // Открытие/закрытие мобильной клавиатуры меняет visualViewport.height,
    // не всегда сопровождаясь событием resize на window — пересчитываем позицию и там,
    // и там, чтобы подсказки не оставались позиционированными под уже невидимой (из-за
    // клавиатуры) частью экрана.
    if (window.visualViewport) {
        window.visualViewport.addEventListener('resize', repositionVisibleDropdowns);
    } else {
        window.addEventListener('resize', repositionVisibleDropdowns);
    }

    // Статичный max-height из разметки tournament-details.html (#partnerSearchResults).
    const PARTNER_SEARCH_RESULTS_MAX_HEIGHT = 200;

    function positionDropdown() {
        positionFloatingList(partnerSearch, partnerSearchResults, PARTNER_SEARCH_RESULTS_MAX_HEIGHT);
    }

    function renderSearchResults(players, isError) {
        partnerSearchResults.innerHTML = '';
        if (isError) {
            partnerSearchResults.innerHTML =
                `<li style="padding:.6rem 1rem; color:#A13F31; font-size:.9rem;">${t('details.search.error')}</li>`;
        } else if (!players.length) {
            partnerSearchResults.innerHTML =
                `<li style="padding:.6rem 1rem; color:#9ca3af; font-size:.9rem;">${t('details.search.no_results')}</li>`;
        } else {
            players.forEach(p => {
                const li = document.createElement('li');
                li.style.cssText = 'padding:.6rem 1rem; cursor:pointer; border-bottom:1px solid #f3f4f6;';
                const name = document.createElement('div');
                name.style.fontWeight = '500';
                name.textContent = p.nombreCompleto;
                li.appendChild(name);
                if (p.nivelJugador || p.playingSide) {
                    const level = document.createElement('div');
                    level.style.cssText = 'font-size:.82rem; color:#6b7280;';
                    level.textContent = window.PadelPlayingSide?.format(p.nivelJugador, p.playingSide) ?? p.nivelJugador;
                    li.appendChild(level);
                }
                li.addEventListener('mousedown', () => selectPartner(p));
                li.addEventListener('mouseover', () => { li.style.background = '#f9fafb'; });
                li.addEventListener('mouseout', () => { li.style.background = ''; });
                partnerSearchResults.appendChild(li);
            });
        }
        positionDropdown();
        partnerSearchResults.style.display = 'block';
    }

    function showModal(tournamentId) {
        if (partnerModal && !partnerModal.classList.contains('show')) {
            partnerModal.classList.add('show');
            window.trackTournamentRegistrationFormOpened?.(tournamentId);
        }
    }

    function showInfoMessage(message, type = 'info') {
        if (partnerInfoMessage && infoMessageText) {
            infoMessageText.textContent = message;
            partnerInfoMessage.style.display = 'flex';
            const icon = partnerInfoMessage.querySelector('i');
            if (icon) {
                icon.style.color = type === 'warning' ? '#ffc107' :
                    type === 'success' ? '#28a745' :
                        '#FF6B35';
            }
        }
    }

    function hideInfoMessage() {
        if (partnerInfoMessage) {
            partnerInfoMessage.style.display = 'none';
        }
    }

    let resultTimer;
    let resultVersion = 0;
    function showResultModal(type, title, message, registration = false) {
        const version = ++resultVersion;
        clearTimeout(resultTimer);
        const resultModal = document.getElementById('resultModal');
        const resultModalBody = document.getElementById('resultModalBody');

        if (!resultModal || !resultModalBody) return;
        resultModal.dataset.reloadAfterClose = String(type === 'success');

        let icon = '';
        switch(type) {
            case 'success':
                icon = '<i class="fas fa-check-circle" style="color: #28a745; font-size: 3rem;"></i>';
                break;
            case 'error':
                icon = '<i class="fas fa-times-circle" style="color: #dc3545; font-size: 3rem;"></i>';
                break;
            default:
                icon = '<i class="fas fa-info-circle" style="color: #FF6B35; font-size: 3rem;"></i>';
        }

        resultModalBody.innerHTML = `
            ${icon}
            <h4 style="margin: 16px 0 8px;">${title}</h4>
            <p style="color: #6c757d; margin: 0;">${message}</p>
        `;

        resultModal.classList.add('show');

        if (type === 'success') {
            const prompt = registration && window.PlayerTelegramRegistration?.mount(resultModal);
            Promise.resolve(prompt).then(shown => {
                if (shown || version !== resultVersion) return;
                resultTimer = setTimeout(() => {
                    resultModal.classList.remove('show');
                    window.location.reload();
                }, 3000);
            });
        }
    }

    // Окно подтверждения успешной ИНДИВИДУАЛЬНОЙ регистрации (status=CONFIRMED),
    // отдельно от showResultModal - не закрывается по таймеру, т.к. текст длиннее.
    function showRegistrationConfirmModal(tournamentType, cancellationDeadline) {
        const modal = document.getElementById('registrationConfirmModal');
        const body = document.getElementById('registrationConfirmModalBody');
        if (!modal || !body) return;

        let rulesHtml;
        if (tournamentType === 'CANCHA_ABIERTA') {
            rulesHtml = `
                <p class="reg-confirm-subtitle">${t('regConfirm.cancha.subtitle')}</p>
                <div class="reg-confirm-info-box">
                    <p>${t('regConfirm.cancha.rule1')}</p>
                    <p>${t('regConfirm.cancha.rule2')}</p>
                </div>`;
        } else if (tournamentType === 'PADEL_CLINIC') {
            // Финансовые условия отмены как у индивидуального турнира,
            // но без штрафа за опоздание — Padel Clinic не соревновательный формат.
            rulesHtml = `
                <p class="reg-confirm-subtitle">${t('regConfirm.clinic.subtitle')}</p>
                <div class="reg-confirm-info-box">
                    <div class="reg-confirm-info-box__title">
                        <i class="fas fa-info-circle"></i> ${t('regConfirm.individual.rulesTitle')}
                    </div>
                    <ul class="reg-confirm-rules">
                        <li>${t('regConfirm.clinic.rule1', cancellationDeadline)}</li>
                        <li>${t('regConfirm.clinic.rule2', cancellationDeadline)}</li>
                        <li>${t('regConfirm.clinic.rule3')}</li>
                        <li>${t('regConfirm.clinic.rule4')}</li>
                    </ul>
                </div>`;
        } else {
            rulesHtml = `
                <p class="reg-confirm-subtitle">${t('regConfirm.individual.subtitle')}</p>
                <div class="reg-confirm-info-box">
                    <div class="reg-confirm-info-box__title">
                        <i class="fas fa-info-circle"></i> ${t('regConfirm.individual.rulesTitle')}
                    </div>
                    <ul class="reg-confirm-rules">
                        <li>${t('regConfirm.individual.rule1', cancellationDeadline)}</li>
                        <li>${t('regConfirm.individual.rule2', cancellationDeadline)}</li>
                        <li>${t('regConfirm.individual.rule3')}</li>
                        <li>${t('regConfirm.individual.rule4')}</li>
                        <li>${t('regConfirm.individual.rule5')}</li>
                    </ul>
                </div>`;
        }

        body.innerHTML = `
            <i class="fas fa-check-circle" style="color: #28a745; font-size: 3rem;"></i>
            <h4 class="reg-confirm-title">${t('regConfirm.title')}</h4>
            ${rulesHtml}
        `;

        modal.classList.add('show');
        window.PlayerTelegramRegistration?.mount(modal);
    }

    const registrationConfirmModalOkBtn = document.getElementById('registrationConfirmModalOkBtn');
    if (registrationConfirmModalOkBtn) {
        registrationConfirmModalOkBtn.textContent = t('regConfirm.btn.ok');
        registrationConfirmModalOkBtn.addEventListener('click', function() {
            window.location.reload();
        });
    }

    // ===== КНОПКИ РЕГИСТРАЦИИ =====
    const registerBtn = document.querySelector('.btn-register');
    const cancelBtn = document.querySelector('button.btn-cancel');

    const registrationLevelStatus = document.getElementById('registrationLevelStatus');
    let registrationLevelMissing = registerBtn?.dataset.registrationLevelMissing === 'true';

    function askForRegistrationLevel(tournamentId, onSaved) {
        registrationLevelMissing = true;
        LevelCheck.show(tournamentId, () => {
            registrationLevelMissing = false;
            onSaved?.();
        });
    }

    function continueSingleRegistration(button) {
        if (registrationLevelStatus) registrationLevelStatus.textContent = t('level.registration.saved');
        button.focus();
    }

    function openPairRegistration(tournamentId, tournamentName) {
        ContactCheck.beforeRegister(tournamentId, tournamentName, () => {
            const modalTournamentId = document.getElementById('modalTournamentId');
            const modalTournamentName = document.getElementById('modalTournamentName');
            if (modalTournamentId) modalTournamentId.value = tournamentId;
            if (modalTournamentName) modalTournamentName.textContent = tournamentName;

            showModal(tournamentId);
        });
    }

    if (registerBtn) {
        console.log('✅ Register button found');

        const newRegisterBtn = registerBtn.cloneNode(true);
        registerBtn.parentNode.replaceChild(newRegisterBtn, registerBtn);

        newRegisterBtn.addEventListener('click', function(event) {
            const tournamentId = this.dataset.tournamentId;
            const tournamentName = this.dataset.tournamentName;

            console.log('Register clicked for tournament:', tournamentId, tournamentName);
            console.log('Tournament modalidad:', window.tournament?.modalidad);

            event.preventDefault();
            event.stopPropagation();

            const isPair = isDoubleTournament();
            if (registrationLevelMissing) {
                askForRegistrationLevel(tournamentId, () => {
                    if (isPair) openPairRegistration(tournamentId, tournamentName);
                    else continueSingleRegistration(newRegisterBtn);
                });
                return;
            }

            if (registrationLevelStatus) registrationLevelStatus.textContent = '';
            if (isPair) {
                openPairRegistration(tournamentId, tournamentName);
            } else {
                // ВСЯ ЛОГИКА РЕГИСТРАЦИИ В ContactCheck
                if (typeof ContactCheck !== 'undefined' && ContactCheck.beforeRegister) {
                    ContactCheck.beforeRegister(tournamentId, tournamentName, async () => {
                        // ContactCheck вызовет этот колбэк когда контакты есть
                        // ИЛИ после сохранения контактов
                        const btn = newRegisterBtn;
                        const originalButtonContent = btn.innerHTML;
                        btn.disabled = true;
                        btn.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('details.processing')}`;
                        window.trackTournamentRegistrationStart?.(tournamentId);

                        try {
                            const response = await fetch(`/players/tournaments/${tournamentId}/register`, {
                                method: 'POST',
                                headers: { 'Content-Type': 'application/json' }
                            });

                            const data = await response.json();

                            if (data.success) {
                                window.trackTournamentRegistrationComplete?.(tournamentId, data.status);
                                if (data.status === 'CONFIRMED') {
                                    showRegistrationConfirmModal(window.tournament?.tipo, window.tournament?.cancellationDeadlineFormatted);
                                } else {
                                    showResultModal('success', t('details.success.registered'), t('details.success.waitlist_added'), true);
                                }
                            } else if (data.needLevel) {
                                window.trackClarityRegistrationError?.(tournamentId, 'level_required');
                                btn.disabled = false;
                                btn.innerHTML = originalButtonContent;
                                askForRegistrationLevel(tournamentId, () => continueSingleRegistration(btn));
                            } else {
                                window.trackClarityRegistrationError?.(tournamentId, 'registration_rejected');
                                btn.disabled = false;
                                btn.innerHTML = originalButtonContent;

                                const modalBody = document.getElementById('resultModalBody');
                                const resultModal = document.getElementById('resultModal');
                                if (modalBody && resultModal) {
                                    modalBody.innerHTML = `
                                        <i class="fas fa-exclamation-circle"
                                           style="font-size:48px; color:#dc3545; margin-bottom:15px;"></i>
                                        <p style="font-size:16px; margin:0;">${data.message}</p>`;
                                    resultModal.classList.add('show');
                                }
                            }
                        } catch (error) {
                            window.trackClarityRegistrationError?.(tournamentId, 'request_failed');
                            console.error('Error registering:', error);
                            btn.disabled = false;
                            btn.innerHTML = originalButtonContent;
                        }
                    });
                } else {
                    console.error('❌ ContactCheck not available');
                }
            }
        });
    }

    if (window.location.hash === '#tournament-registration' && registerBtn
            && isDoubleTournament() && !isTournamentStarted(window.tournament)) {
        window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search);
        const tournamentId = registerBtn.dataset.tournamentId;
        const tournamentName = registerBtn.dataset.tournamentName;
        if (registrationLevelMissing) {
            askForRegistrationLevel(tournamentId, () => openPairRegistration(tournamentId, tournamentName));
        } else {
            openPairRegistration(tournamentId, tournamentName);
        }
    }

    if (cancelBtn) {
        cancelBtn.addEventListener('click', handleCancellation);
    }

    // Обработка отправки формы парного турнира
    if (submitPartnerBtn) {
        submitPartnerBtn.addEventListener('click', handleDoubleRegistration);
    }

    document.querySelectorAll('#partnerForm .form-control').forEach(input => {
        input.addEventListener('input', function() {
            if (this.classList.contains('is-invalid')) {
                this.classList.remove('is-invalid');
            }
        });
    });

    async function handleDoubleRegistration() {
        const tournamentId = document.getElementById('modalTournamentId').value;
        const mode = document.getElementById('registrationMode').value;

        submitPartnerBtn.disabled = true;
        submitPartnerBtn.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('details.processing')}`;
        hideInfoMessage();
        window.trackTournamentRegistrationStart?.(tournamentId);

        let errorCode = 'request_failed';
        try {
            // Соло-регистрация (SEARCH или ADD_LATER)
            if (mode === 'SEARCH' || mode === 'ADD_LATER') {
                const shareContacts = mode === 'SEARCH'
                    && document.getElementById('shareContactsCheckbox')?.checked;

                const response = await fetch(`/api/tournaments/double/${tournamentId}/register-solo`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ soloType: mode, shareContacts: !!shareContacts })
                });
                const data = await response.json();

                if (response.ok) {
                    window.trackTournamentRegistrationComplete?.(tournamentId, mode);
                    closeModal();
                    loadLookingForPartner(tournamentId);
                    const soloMsg = mode === 'SEARCH' ? t('details.success.solo_search') : t('details.success.solo_later');
                    showResultModal('success', t('details.success.ready'), soloMsg, true);
                } else if (data.needLevel) {
                    window.trackClarityRegistrationError?.(tournamentId, 'level_required');
                    submitPartnerBtn.disabled = false;
                    submitPartnerBtn.innerHTML = '<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText"></span>';
                    setRegistrationMode(mode);
                    askForRegistrationLevel(tournamentId);
                } else {
                    window.trackClarityRegistrationError?.(tournamentId, 'registration_rejected');
                    showInfoMessage(data.fieldErrors?.[0]?.message || data.message || data.detail || t('details.error.process'), 'error');
                    submitPartnerBtn.disabled = false;
                    submitPartnerBtn.innerHTML = `<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText">${t('details.mode.register_pair')}</span>`;
                }
                return;
            }

            // Режим WITH_PARTNER
            const firstName = document.getElementById('partnerFirstName').value.trim();
            const lastName  = document.getElementById('partnerLastName').value.trim();
            const phone     = document.getElementById('partnerPhone').value.trim();
            const telegramUsername = document.getElementById('partnerTelegram').value.trim();
            const existingUserId = document.getElementById('selectedPartnerId').value;

            let isValid = true;
            if (!existingUserId) {
                if (window.PlayerNames && !window.PlayerNames.validate(document.getElementById('partnerFirstName'), document.getElementById('partnerLastName'))) isValid = false;
                if (!firstName) { document.getElementById('partnerFirstName').classList.add('is-invalid'); isValid = false; }
                if (!lastName)  { document.getElementById('partnerLastName').classList.add('is-invalid');  isValid = false; }
                const phoneRegex = /^\+?[0-9\s\-\(\)]{8,20}$/;
                if (!phone || !phoneRegex.test(phone)) { document.getElementById('partnerPhone').classList.add('is-invalid'); isValid = false; }
            }

            if (!isValid) {
                window.trackClarityRegistrationError?.(tournamentId, 'required_fields');
                showInfoMessage(t('details.error.required_fields'), 'warning');
                submitPartnerBtn.disabled = false;
                submitPartnerBtn.innerHTML = `<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText">${t('details.mode.register_pair')}</span>`;
                return;
            }

            const partnerData = existingUserId ? { existingUserId: Number(existingUserId) } : {
                nombre: firstName,
                apellido: lastName,
                telefono: phone || null,
                telegramUsername: telegramUsername || null
            };
            const partnerName = existingUserId
                ? document.getElementById('selectedPartnerName').textContent
                : [firstName, lastName].join(' ').trim();
            const terms = await window.PairTerms.reviewBooking(tournamentId, partnerName);
            if (terms === null) {
                submitPartnerBtn.disabled = false;
                submitPartnerBtn.textContent = t('details.mode.register_pair');
                return;
            }
            Object.assign(partnerData, terms);
            const response = await fetch(`/api/tournaments/double/${tournamentId}/register`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(partnerData)
            });
            const data = await window.PairRegistrationResponse.read(response);

            if (response.ok && data.success === true) {
                window.trackTournamentRegistrationComplete?.(tournamentId, data.status);
                closeModal();
                let message = '';
                if (data.status === 'PARTNER_INVITED') message = t('details.success.partner_invited');
                else if (data.status === 'CONFIRMED')  message = t('details.success.partner_confirmed');
                else if (data.status === 'WAITLIST')   message = t('details.success.waitlist_pair');
                else message = t('details.success.pair_complete');
                showResultModal('success', t('details.success.registered'), message, true);
            } else if (data.needLevel) {
                window.trackClarityRegistrationError?.(tournamentId, 'level_required');
                submitPartnerBtn.disabled = false;
                submitPartnerBtn.innerHTML = `<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText">${t('details.mode.register_pair')}</span>`;
                askForRegistrationLevel(tournamentId);
            } else {
                window.trackClarityRegistrationError?.(tournamentId, 'registration_rejected');
                showInfoMessage(window.PairRegistrationResponse.message(response, data), 'error');
                submitPartnerBtn.disabled = false;
                submitPartnerBtn.innerHTML = `<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText">${t('details.mode.register_pair')}</span>`;
            }
        } catch (error) {
            window.trackClarityRegistrationError?.(tournamentId, errorCode);
            console.error('Error registering double tournament:', error);
            showInfoMessage(t('common.error.connection'), 'error');
            submitPartnerBtn.disabled = false;
            submitPartnerBtn.innerHTML = `<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText">${t('details.mode.register_pair')}</span>`;
        }
    }

    // ===== БЛОК «ИЩУ ПАРТНЁРА» =====
    function loadLookingForPartner(tournamentId) {
        const block = document.getElementById('lookingForPartnerBlock');
        const list  = document.getElementById('lookingForPartnerList');
        if (!block || !list) return;

        const currentUserIsSolo    = block.dataset.currentUserIsSolo === 'true';
        const currentUserSoloRegId = block.dataset.currentUserSoloRegId;
        const currentUserPlayerId  = block.dataset.currentUserPlayerId;

        fetch(`/api/tournaments/double/${tournamentId}/looking-for-partner`)
            .then(r => r.json())
            .then(players => {
                if (!players.length) {
                    block.style.display = 'none';
                    return;
                }
                block.style.display = '';
                list.innerHTML = players.map(p => {
                    const isOwnCard = String(p.playerId) === String(currentUserPlayerId);
                    const tgUsername = p.telegramUsername ? p.telegramUsername.replace(/^@/, '') : null;
                    const hasTg  = !!tgUsername;
                    const hasWa  = !!p.telefono;
                    let contacts = '';
                    if (p.shareContacts) {
                        if (hasTg || hasWa) {
                            contacts = `<div class="lp-card-contacts">
                                ${hasTg ? `<a class="lp-contact-btn lp-contact-btn--tg" href="https://t.me/${tgUsername}" target="_blank"><i class="fab fa-telegram"></i> Telegram</a>` : ''}
                                ${hasWa ? `<a class="lp-contact-btn lp-contact-btn--wa" href="https://wa.me/${p.telefono.replace(/\D/g,'')}" target="_blank"><i class="fab fa-whatsapp"></i> WhatsApp</a>` : ''}
                            </div>`;
                        } else if (isOwnCard) {
                            contacts = `<div class="lp-card-contacts">
                                <button class="lp-no-contact-hint" tabindex="0"
                                    aria-label="${t('details.no_contact.hint')}">
                                    <i class="fas fa-exclamation-circle"></i>
                                    <span class="lp-no-contact-tooltip">
                                        ${t('details.no_contact.hint')}
                                    </span>
                                </button>
                            </div>`;
                        }
                    }
                    const proposeBtn = (!isOwnCard && currentUserIsSolo && currentUserSoloRegId)
                        ? `<button class="lp-propose-btn"
                                   data-reg-id="${p.registrationId}"
                                   data-player-name="${escapeHtml(p.playerName)}"
                                   onclick="proposePair(${tournamentId}, ${p.registrationId}, '${escapeHtml(p.playerName)}', this)">
                               <i class="fas fa-handshake"></i> ${t('details.proposal.btn')}
                           </button>`
                        : '';
                    const preference = window.PadelPlayingSide?.format(p.nivel, p.playingSide) ?? p.nivel;
                    const nivel = preference ? `<span class="lp-card-nivel">${escapeHtml(preference)}</span>` : '';
                    return `<div class="lp-card">
                        <i class="fas fa-user-circle" style="color:#3b82f6; font-size:1.2rem;"></i>
                        <div class="lp-card-person" style="flex:1;">
                            <div class="lp-card-name">${escapeHtml(p.playerName)}</div>
                            ${nivel}
                        </div>
                        ${contacts}
                        ${proposeBtn}
                    </div>`;
                }).join('');
            })
            .catch(() => { block.style.display = 'none'; });
    }

    window.proposePair = async function(tournamentId, targetRegId, playerName, btn) {
        if (!confirm(`¿Querés proponer pareja a ${playerName}? Se le enviará un email para que acepte.`)) return;
        btn.disabled = true;
        btn.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('details.sending')}`;
        try {
            const res = await fetch(`/api/tournaments/double/${tournamentId}/propose-pair/${targetRegId}`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' }
            });
            const data = await res.json();
            if (data.success) {
                btn.innerHTML = `<i class="fas fa-check"></i> ${t('details.proposal.sent')}`;
                btn.style.background = '#22c55e';
            } else {
                btn.disabled = false;
                btn.innerHTML = `<i class="fas fa-handshake"></i> ${t('details.proposal.btn')}`;
                alert(data.fieldErrors?.[0]?.message || data.message || data.detail || 'Error al enviar la propuesta');
            }
        } catch (e) {
            btn.disabled = false;
            btn.innerHTML = `<i class="fas fa-handshake"></i> ${t('details.proposal.btn')}`;
            alert(t('common.error.connection'));
        }
    };

    // Загружаем блок при старте если DOBLES турнир
    const lpBlock = document.getElementById('lookingForPartnerBlock');
    if (lpBlock) {
        const tid = window.tournament?.id;
        if (tid) loadLookingForPartner(tid);
    }

    async function handleCancellation(event) {
        const button = event.currentTarget;
        const tournamentId = button.dataset.tournamentId;
        const tournamentName = button.dataset.tournamentName;

        // Получаем модальное окно
        const cancelModal = document.getElementById('cancelModal');
        const cancelModalTournamentName = document.getElementById('cancelModalTournamentName');
        const cancelReason = document.getElementById('cancelReason');
        const confirmCancelBtn = document.getElementById('confirmCancelBtn');

        if (!cancelModal) {
            console.error('Cancel modal not found');
            return;
        }

        // Устанавливаем название турнира в модалке
        if (cancelModalTournamentName) {
            cancelModalTournamentName.innerHTML = t('details.cancel.confirm', `<strong>"${escapeHtml(tournamentName)}"</strong>`);
        }

        // Очищаем поле причины
        if (cancelReason) {
            cancelReason.value = '';
        }

        // Показываем модальное окно
        cancelModal.classList.add('show');
        cancelModal.style.display = 'block';

        // Убираем старые обработчики
        const newConfirmBtn = confirmCancelBtn.cloneNode(true);
        confirmCancelBtn.parentNode.replaceChild(newConfirmBtn, confirmCancelBtn);

        // Обработчик подтверждения
        newConfirmBtn.addEventListener('click', async () => {
            const reason = cancelReason ? cancelReason.value.trim() : '';

            // Закрываем модальное окно
            cancelModal.classList.remove('show');
            cancelModal.style.display = 'none';

            // Блокируем кнопку и показываем спиннер
            button.disabled = true;
            button.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('details.processing')}`;

            try {
                const url = `/players/tournaments/${tournamentId}/cancel` +
                    (reason ? `?reason=${encodeURIComponent(reason)}` : '');

                const response = await fetch(url, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' }
                });

                const data = await response.json();

                if (data.success) {
                    showResultModal('success', t('common.cancel.success'), t('details.success.cancelled'));
                } else {
                    button.disabled = false;
                    button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('details.btn.cancel_registration')}`;
                    showResultModal('error', 'Error', data.message);
                }
            } catch (error) {
                console.error('Error cancelling:', error);
                button.disabled = false;
                button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('details.btn.cancel_registration')}`;
                showResultModal('error', 'Error', t('details.error.process'));
            }
        });

        // Обработчик закрытия модалки по клику на фон
        const closeModalHandler = () => {
            cancelModal.classList.remove('show');
            cancelModal.style.display = 'none';
        };

        // Убираем старые обработчики закрытия
        const closeButtons = cancelModal.querySelectorAll('[data-dismiss="modal"]');
        closeButtons.forEach(btn => {
            const newBtn = btn.cloneNode(true);
            btn.parentNode.replaceChild(newBtn, btn);
            newBtn.addEventListener('click', closeModalHandler);
        });

        // Закрытие по клику вне модалки
        cancelModal.addEventListener('click', (e) => {
            if (e.target === cancelModal) {
                closeModalHandler();
            }
        });
    }

// Функция для экранирования HTML
    function escapeHtml(text) {
        if (!text) return '';
        const div = document.createElement('div');
        div.textContent = text;
        return div.innerHTML;
    }

    // ===== Функции для шаринга =====
    window.shareOnWhatsApp = function() {
        const url = encodeURIComponent(window.location.href);
        const text = encodeURIComponent(document.querySelector('h1').textContent);
        window.open(`https://wa.me/?text=${text}%20${url}`, '_blank');
    };

    window.shareOnFacebook = function() {
        const url = encodeURIComponent(window.location.href);
        window.open(`https://www.facebook.com/sharer/sharer.php?u=${url}`, '_blank');
    };

    window.shareOnTwitter = function() {
        const url = encodeURIComponent(window.location.href);
        const text = encodeURIComponent(document.querySelector('h1').textContent);
        window.open(`https://twitter.com/intent/tweet?text=${text}&url=${url}`, '_blank');
    };

    window.shareByEmail = function() {
        const subject = encodeURIComponent(document.querySelector('h1').textContent);
        const body = encodeURIComponent(`Mira este torneo de padel: ${window.location.href}`);
        window.location.href = `mailto:?subject=${subject}&body=${body}`;
    };
});

// Парсит fechaInicio+horaInicio турнира в JS Date. El formato depende del origen:
// tournamentJson (Jackson) entrega arrays [2026,4,5]/[18,0], window.tournament
// (Thymeleaf JS-inlining) entrega strings "2026-04-04"/"18:00:00".
function parseTournamentStart(tournament) {
    if (!tournament) return null;

    const fechaInicio = tournament.fechaInicio;
    const horaInicio = tournament.horaInicio;

    if (Array.isArray(fechaInicio) && Array.isArray(horaInicio)) {
        // Формат массива: [2026, 4, 5] + [18, 0]
        return new Date(fechaInicio[0], fechaInicio[1] - 1, fechaInicio[2],
            horaInicio[0], horaInicio[1], 0);
    }
    if (typeof fechaInicio === 'string') {
        // Формат строки: "2026-04-04 18:00:00"
        if (typeof horaInicio === 'string') {
            return new Date((fechaInicio + ' ' + horaInicio).replace(' ', 'T'));
        }
        return new Date(fechaInicio.replace(' ', 'T'));
    }
    return null;
}

// Функция для проверки, начался ли турнир (аналог той, что в карточке)
function isTournamentStarted(tournament) {
    if (!tournament) return false;

    // Проверка по статусу
    const closedStatuses = ['FINALIZADO', 'CANCELADO', 'CERRADO'];
    if (closedStatuses.includes(tournament.estado)) {
        return true;
    }

    const start = parseTournamentStart(tournament);
    if (!start || isNaN(start.getTime())) return false;

    const now = new Date();
    return now > start;
}

const registrationStarted = isTournamentStarted(window.tournament);
const bookingPanel = document.querySelector('.tournament-booking-panel');

if (!registrationStarted && window.tournament) {
    const status = TournamentAvailability.getStatus(window.tournament);
    const availabilityLabel = t(TournamentAvailability.labelKey(status));
    if (bookingPanel) {
        bookingPanel.querySelector('.tournament-booking-availability').textContent = availabilityLabel;
        bookingPanel.dataset.availability = status;
    }
    const teamAvailability = document.querySelector('[data-team-playoff-availability]');
    if (teamAvailability) {
        teamAvailability.querySelector('.spots-text').textContent = availabilityLabel;
        teamAvailability.querySelector('.spots-available').classList.add(
            status === 'full' ? 'spots-full' : 'spots-good');
        teamAvailability.hidden = false;
    }
}

// Затем, в том месте где ищешь registerBtn, добавь блокировку:
const registerBtn = document.querySelector('.btn-register');

if (registerBtn) {
    // Проверяем, нужно ли заблокировать кнопку
    if (registrationStarted) {
        // Блокируем кнопку
        registerBtn.disabled = true;
        registerBtn.style.opacity = '0.6';
        registerBtn.style.cursor = 'not-allowed';
        registerBtn.innerHTML = `<i class="fas fa-clock"></i> ${t('details.status.closed')}`;

        // Добавляем пояснение рядом
        const parentDiv = registerBtn.closest('.registration-actions') || registerBtn.parentElement;
        const closedMessage = document.createElement('div');
        closedMessage.className = 'registration-closed';
        closedMessage.style.marginTop = '0.5rem';
        closedMessage.innerHTML = `<i class="fas fa-calendar-times"></i> <span>${t('details.status.deadline')}</span>`;

        // Удаляем старый, если есть, и добавляем новый
        const oldMessage = parentDiv.querySelector('.registration-closed:not(:last-child)');
        if (oldMessage && oldMessage.innerHTML.includes('Fecha de registro')) {
            oldMessage.remove();
        }
        parentDiv.appendChild(closedMessage);

        console.log('🔒 Registration button blocked - tournament already started');
    } else {
        // Твой существующий код для registerBtn (клонирование и addEventListener)
        // ... весь остальной код, который у тебя уже есть ...
    }
}
