/**
 * Padel Core - Dashboard JavaScript
 */

document.addEventListener('DOMContentLoaded', function() {
    'use strict';

    function isTournamentStarted(tournament) {
        // Проверка по статусу
        const closedStatuses = ['FINALIZADO', 'CANCELADO', 'CERRADO'];
        if (closedStatuses.includes(tournament.estado)) {
            return true;
        }

        let start = null;

        const fechaInicio = tournament.fechaInicio;
        const horaInicio  = tournament.horaInicio;

        if (Array.isArray(fechaInicio) && Array.isArray(horaInicio)) {
            // Формат массива: [2026, 4, 5] + [18, 0]
            start = new Date(fechaInicio[0], fechaInicio[1] - 1, fechaInicio[2],
                horaInicio[0], horaInicio[1], 0);
        } else if (typeof fechaInicio === 'string') {
            // Формат строки: "2026-04-04 18:00:00" или "2026-04-04T18:00:00"
            // Если hora отдельно — добавляем
            if (typeof horaInicio === 'string') {
                start = new Date((fechaInicio + ' ' + horaInicio).replace(' ', 'T'));
            } else {
                start = new Date(fechaInicio.replace(' ', 'T'));
            }
        }

        if (!start || isNaN(start.getTime())) return false;

        const now = new Date();
        console.log(`[isTournamentStarted] ${tournament.nombre}: start=${start}, now=${now}, started=${now > start}`);
        return now > start;
    }

    // ===== БУРГЕР-МЕНЮ =====
    const navbarToggler = document.getElementById('navbarToggler');
    const navbarNav = document.getElementById('navbarNav');

    if (navbarToggler && navbarNav) {
        console.log('✅ Dashboard: найдены элементы меню');

        // Убираем старые обработчики
        const newToggler = navbarToggler.cloneNode(true);
        navbarToggler.parentNode.replaceChild(newToggler, navbarToggler);

        // Добавляем обработчик
        newToggler.addEventListener('click', function(e) {
            e.preventDefault();
            e.stopPropagation();

            navbarNav.classList.toggle('show');
            console.log('🍔 Меню дашборда:', navbarNav.classList.contains('show') ? 'открыто' : 'закрыто');
        });

        // Закрываем меню при клике на ссылку
        navbarNav.querySelectorAll('a').forEach(link => {
            link.addEventListener('click', () => {
                navbarNav.classList.remove('show');
            });
        });

        // Закрываем меню при клике вне его
        document.addEventListener('click', (e) => {
            if (navbarNav.classList.contains('show') &&
                !navbarNav.contains(e.target) &&
                !newToggler.contains(e.target)) {
                navbarNav.classList.remove('show');
            }
            setTimeout(() => {
                const modal = document.getElementById('partnerModal');
                console.log('🔍 Проверка модального окна после загрузки:', modal ? '✅ найдено' : '❌ не найдено');
                if (modal) {
                    console.log('📌 Классы модального окна:', modal.className);
                    console.log('📌 Стили модального окна:', modal.style.display);
                }
            }, 1000);
        });
    }

    // Маппинги для отображения значений
    const displayMaps = {
        nivel: {
            'TODOS': t('enum.nivel.todos'),
            // Новые уровни
            'SUMA_15': t('enum.nivel.suma15'),
            'SUMA_13': t('enum.nivel.suma13'),
            'D9': t('enum.nivel.d9'),
            'D7': t('enum.nivel.d7'),
            'D8': t('enum.nivel.d8'),
            'D7_D8': t('enum.nivel.d7_d8'),
            'D6': t('enum.nivel.d6'),
            'C7_C6': t('enum.nivel.c7_c6'),
            // Существующие уровни
            'C9': t('enum.nivel.c9'),
            'C8': t('enum.nivel.c8'),
            'C7': t('enum.nivel.c7'),
            'C6': t('enum.nivel.c6'),
            'C4': t('enum.nivel.c4'),
            'C3': t('enum.nivel.c3'),
            'C4_C3': t('enum.nivel.c4_c3'),
            'C5': t('enum.nivel.c5'),
            'PRINCIPIANTES': t('enum.nivel.principiantes')
        },
        tipo: {
            'KING_OF_COURT':    t('enum.tipo.koc'),
            'AMERICANO':        t('enum.tipo.americana'),
            'AMERICANO_TEAMS':  t('enum.tipo.americano_teams'),
            'CANCHA_ABIERTA':   t('enum.tipo.cancha_abierta'),
            'PADEL_CLINIC':     t('enum.tipo.padel_clinic')
        },
        estado: {
            'REGISTRO_ABIERTO': t('enum.estado.open'),
            'PUBLICADO': t('enum.estado.published'),
            'BORRADOR': t('enum.estado.draft'),
            'CERRADO': t('enum.estado.closed'),
            'FINALIZADO': t('enum.estado.finished'),
            'CANCELADO': t('enum.estado.cancelled')
        },
        genero: {
            'MASCULINO': t('enum.genero.m'),
            'FEMENINO': t('enum.genero.f'),
            'MIXTO': t('enum.genero.mix')
        },
        modalidad: {
            'INDIVIDUAL': t('enum.modalidad.individual'),
            'DOBLES': t('enum.modalidad.doubles')
        }
    };

    // Элементы фильтров
    const toggleFilters = document.getElementById('toggleFilters');
    const filtersPanel = document.getElementById('filtersPanel');
    const applyFilters = document.getElementById('applyDashboardFilters');
    const clearFilters = document.getElementById('clearDashboardFilters');
    const generoSelect = document.getElementById('dashboardGenero');
    const nivelSelect = document.getElementById('dashboardNivel');
    const tipoSelect = document.getElementById('dashboardTipo');
    const torneosGrid = document.getElementById('dashboardTorneosGrid');
    const visibleCount = document.getElementById('visibleCount');
    const totalCount = document.getElementById('totalCount');
    const noTournamentsMessage = document.getElementById('noTournamentsMessage');
    const resultsCounter = document.getElementById('resultsCounter');
    const modalidadSelect = document.getElementById('dashboardModalidad');

    // Данные турниров
    const tournaments = window.tournamentData || [];
    const historicalTournaments = window.historicalData || [];
    const myTournamentIds = new Set(window.myTournamentIds || []);
    document.addEventListener('participation:declined', ({ detail: tournamentId }) => {
        myTournamentIds.delete(tournamentId);
        updateTabCounts();
        renderTournaments();
    });

    console.log('🏆 Турниров загружено:', tournaments.length);
    console.log('📋 Мои турниры:', myTournamentIds.size, 'ID:', [...myTournamentIds]);

    const cardActions = window.DashboardEventActions?.create(() => {
        if (cardActions.ready) {
            myTournamentIds.clear();
            cardActions.ids().forEach(id => myTournamentIds.add(id));
        }
        updateTabCounts();
        applyFiltersFunction();
    });

    // === Вкладки ===
    let currentTab = 'mis'; // Дефолт: мои предстоящие

    function getTabBaseList() {
        if (cardActions?.ready) return cardActions.list(currentTab, tournaments, historicalTournaments)
            .filter(item => currentTab === 'historial' || !isTournamentStarted(item));
        switch (currentTab) {
            case 'mis':
                return tournaments.filter(t => myTournamentIds.has(t.id) && !isTournamentStarted(t));
            case 'historial':
                return [...historicalTournaments];
            case 'todos':
            default:
                return tournaments.filter(t => !isTournamentStarted(t) && !myTournamentIds.has(t.id));
        }
    }

    function updateTabCounts() {
        const misList    = cardActions?.ready ? cardActions.list('mis', tournaments, historicalTournaments) : tournaments.filter(t => myTournamentIds.has(t.id) && !isTournamentStarted(t));
        const todosList  = cardActions?.ready ? cardActions.list('todos', tournaments, historicalTournaments).filter(item => !isTournamentStarted(item)) : tournaments.filter(t => !isTournamentStarted(t) && !myTournamentIds.has(t.id));
        const countMis   = document.getElementById('countMis');
        const countTodos = document.getElementById('countTodos');
        const countHist  = document.getElementById('countHistorial');
        if (countMis)   countMis.textContent   = misList.length;
        if (countTodos) countTodos.textContent  = todosList.length;
        if (countHist)  countHist.textContent   = cardActions?.ready ? cardActions.list('historial', tournaments, historicalTournaments).length : historicalTournaments.length;
    }

    window.switchTab = function(tab) {
        currentTab = tab;
        // Обновляем стиль кнопок
        document.getElementById('tabMisTorneos')?.classList.toggle('active', tab === 'mis');
        document.getElementById('tabTodos')?.classList.toggle('active', tab === 'todos');
        document.getElementById('tabHistorial')?.classList.toggle('active', tab === 'historial');
        // Сбрасываем фильтры
        if (generoSelect) generoSelect.value = 'todos';
        if (nivelSelect) nivelSelect.value = 'todos';
        if (tipoSelect) tipoSelect.value = 'todos';
        if (modalidadSelect) modalidadSelect.value = 'todos';
        if (filtersPanel) filtersPanel.style.display = 'none';
        if (toggleFilters) toggleFilters.innerHTML = `<i class="fas fa-sliders-h"></i> ${t('filter.toggle.open')}`;
        // Рендер
        filteredTournaments = getTabBaseList();
        renderTournaments();
    };

    // Текущие отфильтрованные турниры
    let filteredTournaments = [];

    // Показать/скрыть панель фильтров
    if (toggleFilters) {
        toggleFilters.addEventListener('click', () => {
            const isHidden = filtersPanel.style.display === 'none' || filtersPanel.style.display === '';
            filtersPanel.style.display = isHidden ? 'block' : 'none';
            toggleFilters.innerHTML = isHidden ?
                `<i class="fas fa-times"></i> ${t('filter.toggle.close')}` :
                `<i class="fas fa-sliders-h"></i> ${t('filter.toggle.open')}`;
        });
    }

    // Применить фильтры
    if (applyFilters) {
        applyFilters.addEventListener('click', applyFiltersFunction);
    }

    // Очистить фильтры
    if (clearFilters) {
        clearFilters.addEventListener('click', () => {
            if (generoSelect) generoSelect.value = 'todos';
            if (nivelSelect) nivelSelect.value = 'todos';
            if (tipoSelect) tipoSelect.value = 'todos';
            if (modalidadSelect) modalidadSelect.value = 'todos';
            applyFiltersFunction();
        });
    }

    // Функция применения фильтров
    function applyFiltersFunction() {
        const filters = {
            genero: generoSelect ? generoSelect.value : 'todos',
            nivel: nivelSelect ? nivelSelect.value : 'todos',
            tipo: tipoSelect ? tipoSelect.value : 'todos',
            modalidad: modalidadSelect ? modalidadSelect.value : 'todos'
        };

        console.log('🔍 Применяем фильтры:', filters);

        filteredTournaments = getTabBaseList().filter(tournament => {
            // Фильтр по полу - сравниваем напрямую с enum значениями
            if (filters.genero !== 'todos') {
                if (tournament.generoFormato !== filters.genero) {
                    return false;
                }
            }

            // Фильтр учитывает отдельные уровни и границы диапазонов.
            if (filters.nivel !== 'todos') {
                if (!window.PadelLevels.matches(tournament.categoriaNivel, filters.nivel)) {
                    return false;
                }
            }

            // Фильтр по типу
            if (filters.tipo !== 'todos') {
                if (tournament.tipo !== filters.tipo) {
                    return false;
                }
            }

            // ✅ НОВЫЙ ФИЛЬТР: по модальности (SINGLES/DOBLES)
            if (filters.modalidad !== 'todos') {
                if (tournament.modalidad !== filters.modalidad) {
                    return false;
                }
            }

            return true;
        });

        console.log('✅ Найдено турниров:', filteredTournaments.length);

        // Логируем распределение по уровням после фильтрации
        const nivelCounts = {};
        filteredTournaments.forEach(t => {
            const nivel = t.categoriaNivel || 'undefined';
            nivelCounts[nivel] = (nivelCounts[nivel] || 0) + 1;
        });
        console.log('📊 Распределение по уровням после фильтрации:', nivelCounts);

        renderTournaments();
    }


    // Отрисовка турниров
    function renderTournaments() {
        if (!torneosGrid) return;

        // Обновляем счетчики
        if (visibleCount) visibleCount.textContent = filteredTournaments.length;
        if (totalCount) totalCount.textContent = getTabBaseList().length;

        if (filteredTournaments.length === 0) {
            torneosGrid.innerHTML = '';
            // Подсказки зависят от вкладки
            const title  = document.getElementById('emptyStateTitle');
            const text   = document.getElementById('emptyStateText');
            const hint   = document.getElementById('emptyStateHint');
            if (currentTab === 'mis') {
                if (title) title.textContent = t('dashboard.empty.my');
                if (text)  text.textContent  = t('dashboard.empty.my.desc');
                if (hint)  { hint.innerHTML = t('dashboard.empty.my.hint', `<a href="#" onclick="switchTab('todos');return false;">${t('dashboard.tab.all')}</a>`); hint.style.display = ''; }
            } else if (currentTab === 'historial') {
                if (title) title.textContent = t('dashboard.empty.history');
                if (text)  text.textContent  = t('dashboard.empty.history.desc');
                if (hint)  hint.style.display = 'none';
            } else {
                if (title) title.textContent = t('dashboard.empty.all');
                if (text)  text.textContent  = t('dashboard.empty.all.desc');
                if (hint)  hint.style.display = 'none';
            }
            if (noTournamentsMessage) noTournamentsMessage.style.display = 'block';
            if (resultsCounter) resultsCounter.style.display = 'none';
            return;
        }

        if (noTournamentsMessage) noTournamentsMessage.style.display = 'none';
        if (resultsCounter) resultsCounter.style.display = 'block';

        // Очищаем сетку
        torneosGrid.innerHTML = '';

        // Создаем карточки для каждого турнира
        filteredTournaments.forEach(tournament => {
            const card = createTournamentCardElement(tournament);
            torneosGrid.appendChild(card);
        });
    }

    // Прикрепляем обработчики к кнопкам регистрации
    function attachRegistrationHandlers() {
        document.querySelectorAll('.btn-register').forEach(button => {
            button.addEventListener('click', handleRegistration);
        });

        document.querySelectorAll('.btn-cancel').forEach(button => {
            button.addEventListener('click', handleCancellation);
        });
    }

    // Обработчик регистрации
    async function handleRegistration(event) {
        const button = event.currentTarget;
        const tournamentId   = button.dataset.tournamentId;
        const tournamentName = button.dataset.tournamentName;

        const tournament = tournaments.find(t => t.id === parseInt(tournamentId));
        if (tournament?.tipo === 'CANCHA_ABIERTA' && tournament.modalidad !== 'DOBLES') {
            button.disabled = true;
            try {
                const prices = await window.CanchaBookingUI.request(`/api/tournaments/${tournamentId}/booking-prices`);
                if (prices.configured) {
                    window.location.assign(`/torneo/${tournamentId}#tournament-registration`);
                    return;
                }
            } catch {
                showResultModal('error', t('details.error.process'));
                return;
            } finally { button.disabled = false; }
        }

        ContactCheck.beforeRegister(tournamentId, tournamentName, async () => {

            if (tournament && tournament.modalidad === 'DOBLES') {
                // ContactCheck уже проверил и при необходимости сохранил контакты.
                // Теперь можно открывать форму регистрации пары.
                openPartnerModal(tournamentId, tournamentName, tournament);
                return;
            }

            showConfirmModal(
                t('dashboard.confirm.register.title'),
                t('dashboard.confirm.register.msg', tournamentName),
                async () => {
                    button.disabled = true;
                    button.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('common.processing')}`;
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
                                showRegistrationConfirmModal(tournament?.tipo, tournament?.cancellationDeadlineFormatted);
                            } else {
                                showResultModal('success', t('details.success.waitlist_added'), true);
                            }
                            myTournamentIds.add(parseInt(tournamentId));
                            updateTabCounts();
                            applyFiltersFunction();
                        } else if (data.needLevel) {
                            // Попап "указать уровень" вместо обычной ошибки
                            LevelCheck.show(tournamentId);
                            button.disabled = false;
                            button.innerHTML = `<i class="fas fa-plus-circle"></i> ${t('dashboard.card.btn.register')}`;
                        } else {
                            showResultModal('error', data.fieldErrors?.[0]?.message || data.message || data.detail || t('details.error.process'));
                            button.disabled = false;
                            button.innerHTML = `<i class="fas fa-plus-circle"></i> ${t('dashboard.card.btn.register')}`;
                        }
                    } catch (error) {
                        console.error('Error registering:', error);
                        showResultModal('error', t('details.error.process'));
                        button.disabled = false;
                        button.innerHTML = `<i class="fas fa-plus-circle"></i> ${t('dashboard.card.btn.register')}`;
                    }
                }
            );

        });
    }

    // ===== ПОИСК ПАРТНЁРА (дашборд) =====
    const dashPartnerSearch   = document.getElementById('partnerSearch');
    const dashSearchResults   = document.getElementById('partnerSearchResults');
    const dashSelectedCard    = document.getElementById('selectedPartnerCard');
    const dashSelectedId      = document.getElementById('selectedPartnerId');
    const dashClearBtn        = document.getElementById('clearPartnerBtn');
    let   dashSearchTimer     = null;

    const dashManualFields = document.getElementById('manualPartnerFields');

    function dashClearSelectedPartner() {
        if (dashSelectedId)    dashSelectedId.value         = '';
        if (dashSelectedCard)  dashSelectedCard.style.display  = 'none';
        if (dashPartnerSearch) dashPartnerSearch.value      = '';
        if (dashSearchResults) dashSearchResults.style.display = 'none';
        if (dashManualFields)  dashManualFields.style.display  = '';
    }

    function dashSelectPartner(player) {
        dashSelectedId.value = player.id;
        document.getElementById('selectedPartnerName').textContent  = player.nombreCompleto;
        document.getElementById('selectedPartnerLevel').textContent = window.PadelPlayingSide ? window.PadelPlayingSide.format(player.nivelJugador, player.playingSide) : (player.nivelJugador || '');
        document.getElementById('partnerFirstName').value = '';
        document.getElementById('partnerLastName').value = '';
        document.getElementById('partnerTelegram').value = '';
        document.getElementById('partnerPhone').value     = '';
        dashSelectedCard.style.display  = 'flex';
        dashSearchResults.style.display = 'none';
        dashPartnerSearch.value = '';
        if (dashManualFields) dashManualFields.style.display = 'none';
    }

    function dashPositionDropdown() {
        if (!dashPartnerSearch || !dashSearchResults) return;
        const rect      = dashPartnerSearch.getBoundingClientRect();
        const gap       = 4;
        const maxH      = 200;
        const spaceBelow = window.innerHeight - rect.bottom - gap;
        const spaceAbove = rect.top - gap;

        dashSearchResults.style.width = rect.width + 'px';
        dashSearchResults.style.left  = rect.left  + 'px';

        if (spaceBelow >= Math.min(maxH, 80) || spaceBelow >= spaceAbove) {
            dashSearchResults.style.top    = (rect.bottom + gap) + 'px';
            dashSearchResults.style.bottom = 'auto';
        } else {
            dashSearchResults.style.top    = 'auto';
            dashSearchResults.style.bottom = (window.innerHeight - rect.top + gap) + 'px';
        }
    }

    function dashRenderResults(players, isError) {
        dashSearchResults.innerHTML = '';
        if (isError) {
            dashSearchResults.innerHTML =
                `<li style="padding:.6rem 1rem; color:#A13F31; font-size:.9rem;">${t('details.search.error')}</li>`;
        } else if (!players.length) {
            dashSearchResults.innerHTML =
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
                li.addEventListener('mousedown', () => dashSelectPartner(p));
                li.addEventListener('mouseover', () => { li.style.background = '#f9fafb'; });
                li.addEventListener('mouseout',  () => { li.style.background = ''; });
                dashSearchResults.appendChild(li);
            });
        }
        dashPositionDropdown();
        dashSearchResults.style.display = 'block';
    }

    if (dashClearBtn) {
        dashClearBtn.addEventListener('click', () => {
            dashClearSelectedPartner();
            ['partnerFirstName','partnerLastName','partnerTelegram','partnerPhone']
                .forEach(id => { const el = document.getElementById(id); if (el) el.value = ''; });
        });
    }

    if (dashPartnerSearch) {
        dashPartnerSearch.addEventListener('input', () => {
            clearTimeout(dashSearchTimer);
            const query = dashPartnerSearch.value.trim();
            if (query.length < 2) { dashSearchResults.style.display = 'none'; return; }
            dashSearchTimer = setTimeout(async () => {
                const tournamentId = document.getElementById('modalTournamentId').value;
                try {
                    const res = await fetch(
                        `/api/players/search?query=${encodeURIComponent(query)}&tournamentId=${tournamentId}`
                    );
                    if (!res.ok) { dashRenderResults([], true); return; }
                    dashRenderResults(await res.json(), false);
                } catch (e) {
                    dashRenderResults([], true);
                }
            }, 300);
        });

        dashPartnerSearch.addEventListener('blur',  () => {
            setTimeout(() => { dashSearchResults.style.display = 'none'; }, 200);
        });
        dashPartnerSearch.addEventListener('focus', () => {
            if (dashSearchResults.children.length > 0) {
                dashPositionDropdown();
                dashSearchResults.style.display = 'block';
            }
        });
    }

    const dashModalBody = document.querySelector('#partnerModal .modal-body');
    if (dashModalBody) {
        dashModalBody.addEventListener('scroll', () => {
            if (dashSearchResults && dashSearchResults.style.display !== 'none') {
                dashPositionDropdown();
            }
        });
    }

    // ===== РЕЖИМЫ РЕГИСТРАЦИИ =====
    window.dashSetMode = function(mode) {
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
            if (withPartnerSection) withPartnerSection.style.display = '';
            if (searchSection)      searchSection.style.display      = 'none';
            if (addLaterSection)    addLaterSection.style.display     = 'none';
            if (submitBtnText) submitBtnText.textContent = t('details.mode.register_pair');
            modeWithPartner && modeWithPartner.classList.add('mode-btn--active');
        } else if (mode === 'SEARCH') {
            if (withPartnerSection) withPartnerSection.style.display = 'none';
            if (searchSection)      searchSection.style.display      = '';
            if (addLaterSection)    addLaterSection.style.display     = 'none';
            if (submitBtnText) submitBtnText.textContent = t('details.mode.search');
            modeSearch && modeSearch.classList.add('mode-btn--active');
        } else if (mode === 'ADD_LATER') {
            if (withPartnerSection) withPartnerSection.style.display = 'none';
            if (searchSection)      searchSection.style.display      = 'none';
            if (addLaterSection)    addLaterSection.style.display     = '';
            if (submitBtnText) submitBtnText.textContent = t('details.mode.later');
            modeLater && modeLater.classList.add('mode-btn--active');
        }
    };

    // Функция открытия модального окна для парной регистрации
    function openPartnerModal(tournamentId, tournamentName, tournament) {
        const modal = document.getElementById('partnerModal');
        if (!modal) return;

        document.getElementById('modalTournamentName').textContent = tournamentName;
        document.getElementById('modalTournamentId').value         = tournamentId;

        // Сбрасываем режим и форму
        dashSetMode('WITH_PARTNER');
        ['partnerFirstName','partnerLastName','partnerPhone','partnerTelegram']
            .forEach(id => { const el = document.getElementById(id); if (el) el.value = ''; });
        const shareEl = document.getElementById('shareContactsCheckbox');
        if (shareEl) shareEl.checked = false;
        dashClearSelectedPartner();

        const submitBtn = document.getElementById('submitPartnerBtn');
        if (submitBtn) {
            const newBtn = submitBtn.cloneNode(true);
            submitBtn.parentNode.replaceChild(newBtn, submitBtn);
            newBtn.addEventListener('click', () => submitPartnerRegistration(tournamentId));
        }

        modal.querySelectorAll('[data-dismiss="modal"]').forEach(btn => {
            const newBtn = btn.cloneNode(true);
            btn.parentNode.replaceChild(newBtn, btn);
            newBtn.addEventListener('click', e => {
                e.preventDefault();
                modal.style.display = 'none';
                modal.classList.remove('show');
                dashClearSelectedPartner();
                toggleModalAriaHidden(modal, false);
            });
        });

        modal.style.display = 'block';
        modal.classList.add('show');
        toggleModalAriaHidden(modal, true);
    }

    // Отправка данных парной регистрации
    async function submitPartnerRegistration(tournamentId) {
        const mode = document.getElementById('registrationMode')?.value || 'WITH_PARTNER';
        const submitBtn = document.getElementById('submitPartnerBtn');
        if (submitBtn) {
            submitBtn.disabled = true;
            submitBtn.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('common.processing')}`;
        }
        window.trackTournamentRegistrationStart?.(tournamentId);

        const closePartnerModal = () => {
            const modal = document.getElementById('partnerModal');
            if (modal) { modal.style.display = 'none'; modal.classList.remove('show'); }
            dashClearSelectedPartner();
            dashSetMode('WITH_PARTNER');
        };

        const resetBtn = () => {
            if (submitBtn) {
                submitBtn.disabled = false;
                submitBtn.innerHTML = `<i class="fas fa-check-circle"></i> <span id="submitPartnerBtnText">${t('details.mode.register_pair')}</span>`;
            }
        };

        try {
            // Соло-регистрация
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
                    closePartnerModal();
                    myTournamentIds.add(parseInt(tournamentId));
                    updateTabCounts();
                    showResultModal('success', t('details.success.pair_complete'), true);
                    applyFiltersFunction();
                } else if (data.needLevel) {
                    // Попап "указать уровень" вместо обычной ошибки
                    closePartnerModal();
                    LevelCheck.show(tournamentId);
                    resetBtn();
                } else {
                    showResultModal('error', data.fieldErrors?.[0]?.message || data.message || data.detail || t('details.error.process'));
                    resetBtn();
                }
                return;
            }

            // Режим WITH_PARTNER
            const firstName      = document.getElementById('partnerFirstName')?.value.trim();
            const lastName       = document.getElementById('partnerLastName')?.value.trim();
            const phone          = document.getElementById('partnerPhone')?.value.trim();
            const existingUserId = document.getElementById('selectedPartnerId')?.value;

            if (!existingUserId) {
                if (window.PlayerNames && !window.PlayerNames.validate(document.getElementById('partnerFirstName'), document.getElementById('partnerLastName'))) { resetBtn(); return; }
                if (!firstName || !lastName) {
                    showResultModal('error', t('dashboard.error.partner_name'));
                    resetBtn();
                    return;
                }
                const phoneRegex = /^\+?[0-9\s\-\(\)]{8,20}$/;
                if (!phone || !phoneRegex.test(phone)) {
                    showResultModal('error', t('dashboard.error.partner_contact'));
                    resetBtn();
                    return;
                }
            }

            const partnerData = existingUserId ? { existingUserId: Number(existingUserId) } : {
                nombre: firstName,
                apellido: lastName,
                telefono: phone || null,
                telegramUsername: document.getElementById('partnerTelegram')?.value.trim() || null
            };
            const partnerName = existingUserId
                ? document.getElementById('selectedPartnerName').textContent
                : [firstName, lastName].join(' ').trim();
            const terms = await window.PairTerms.reviewBooking(tournamentId, partnerName);
            if (terms === null) {
                resetBtn();
                return;
            }
            Object.assign(partnerData, terms);
            const response = await fetch(`/api/tournaments/double/${tournamentId}/register`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(partnerData)
            });
            const data = await window.PairRegistrationResponse.read(response);

            if (!response.ok || data.success !== true) {
                if (data.needLevel) {
                    // Попап "указать уровень" вместо обычной ошибки
                    LevelCheck.show(tournamentId);
                    resetBtn();
                    return;
                }
                showResultModal('error', window.PairRegistrationResponse.message(response, data));
                resetBtn();
                return;
            }

            window.trackTournamentRegistrationComplete?.(tournamentId, data.status);
            closePartnerModal();
            myTournamentIds.add(parseInt(tournamentId));
            updateTabCounts();
            showResultModal('success', t('dashboard.success.pair_registered'), true);
            applyFiltersFunction();

        } catch (error) {
            console.error('Error:', error);
            showResultModal('error', t('common.error.connection'));
            resetBtn();
        }
    }

    // Показать модальное окно с результатом (успех/ошибка)
    let resultTimer;
    let resultVersion = 0;
    function showResultModal(type, message, registration = false) {
        const version = ++resultVersion;
        clearTimeout(resultTimer);
        const modal = document.getElementById('resultModal');
        if (!modal) return;

        const modalBody = document.getElementById('resultModalBody');
        const icon = type === 'success' ? 'fa-check-circle' : 'fa-exclamation-circle';
        const color = type === 'success' ? '#28a745' : '#dc3545';

        modalBody.innerHTML = `
        <i class="fas ${icon}" style="font-size: 48px; color: ${color}; margin-bottom: 15px;"></i>
        <p style="font-size: 16px; margin: 0;"></p>
    `;
        modalBody.querySelector('p').textContent = message;

        modal.style.display = 'block';
        modal.classList.add('show');
        toggleModalAriaHidden(modal, true);

        const prompt = registration && window.PlayerTelegramRegistration?.mount(modal);
        Promise.resolve(prompt).then(shown => {
            if (shown || version !== resultVersion) return;
            resultTimer = setTimeout(() => {
                toggleModalAriaHidden(modal, false);
                modal.style.display = 'none';
                modal.classList.remove('show');
            }, 3000);
        });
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

        modal.style.display = 'block';
        modal.classList.add('show');
        toggleModalAriaHidden(modal, true);
        window.PlayerTelegramRegistration?.mount(modal);
    }

    const registrationConfirmModalOkBtn = document.getElementById('registrationConfirmModalOkBtn');
    if (registrationConfirmModalOkBtn) {
        registrationConfirmModalOkBtn.textContent = t('regConfirm.btn.ok');
        registrationConfirmModalOkBtn.addEventListener('click', function() {
            const modal = document.getElementById('registrationConfirmModal');
            if (modal) {
                toggleModalAriaHidden(modal, false);
                modal.style.display = 'none';
                modal.classList.remove('show');
            }
        });
    }

// Показать confirmation modal
    function showConfirmModal(title, message, onConfirm, onCancel) {
        const modal = document.getElementById('confirmModal');
        if (!modal) return;

        document.getElementById('confirmModalTitle').textContent = title;
        document.getElementById('confirmModalMessage').textContent = message;

        const confirmBtn = document.getElementById('confirmModalBtn');
        const cancelBtn = document.getElementById('confirmModalCancelBtn');

        // Убираем старые обработчики
        const newConfirmBtn = confirmBtn.cloneNode(true);
        const newCancelBtn = cancelBtn.cloneNode(true);
        confirmBtn.parentNode.replaceChild(newConfirmBtn, confirmBtn);
        cancelBtn.parentNode.replaceChild(newCancelBtn, cancelBtn);

        // Добавляем новые
        newConfirmBtn.addEventListener('click', () => {
            toggleModalAriaHidden(modal, false);
            modal.style.display = 'none';
            modal.classList.remove('show');
            if (onConfirm) onConfirm();
        });

        newCancelBtn.addEventListener('click', () => {
            toggleModalAriaHidden(modal, false);
            modal.style.display = 'none';
            modal.classList.remove('show');
            if (onCancel) onCancel();
        });

        modal.style.display = 'block';
        modal.classList.add('show');
        toggleModalAriaHidden(modal, true);
    }

    // Показать модальное окно отмены для парного турнира
    async function showDoubleCancellationModal(tournamentId, tournamentName, registrationId) {
        const modal = document.getElementById('doubleCancelModal');
        if (!modal) return;

        // Проверяем существование всех необходимых элементов
        const tournamentNameSpan = document.getElementById('doubleCancelTournamentName');
        const tournamentIdInput = document.getElementById('doubleCancelTournamentId');
        const registrationIdInput = document.getElementById('doubleCancelRegistrationId');

        if (!tournamentNameSpan || !tournamentIdInput || !registrationIdInput) {
            console.error('Не найдены необходимые элементы в модальном окне');
            return;
        }

        // Проверяем, зарегистрирован ли партнер
        const isPartnerRegistered = await checkIfPartnerIsRegistered(tournamentId);

        tournamentNameSpan.textContent = tournamentName;
        tournamentIdInput.value = tournamentId;
        registrationIdInput.value = registrationId || '';

        // Находим все опции с проверкой на существование
        const selfRadio = document.querySelector('input[name="cancelOption"][value="self"]');
        const fullRadio = document.querySelector('input[name="cancelOption"][value="full"]');
        const replaceCheckbox = document.getElementById('cancelOptionReplace');

        const selfOption = selfRadio?.closest('.radio-label');
        const fullOption = fullRadio?.closest('.radio-label');
        const replaceOption = replaceCheckbox?.closest('.radio-label');

        // Удаляем существующее сообщение, если оно есть
        const existingMessage = modal.querySelector('.partner-not-registered-message');
        if (existingMessage) {
            existingMessage.remove();
        }

        if (!isPartnerRegistered) {
            // Если партнер не зарегистрирован - отключаем опции self и replace
            if (selfOption) {
                selfOption.style.opacity = '0.5';
                selfOption.style.pointerEvents = 'none';
                selfOption.title = t('dashboard.partner.not_available');
            }

            if (replaceOption) {
                replaceOption.style.opacity = '0.5';
                replaceOption.style.pointerEvents = 'none';
                replaceOption.title = t('dashboard.partner.not_available');
            }

            if (fullOption) {
                fullOption.style.opacity = '1';
                fullOption.style.pointerEvents = 'auto';
                fullOption.title = '';
            }

            // Показываем сообщение
            const messageDiv = document.createElement('div');
            messageDiv.className = 'alert alert-warning partner-not-registered-message';
            messageDiv.innerHTML = `<i class="fas fa-exclamation-triangle"></i> ${t('dashboard.partner.not_registered')}`;

            // Добавляем сообщение в модальное окно
            const modalBody = modal.querySelector('.modal-body');
            const radioGroup = modal.querySelector('.radio-group');

            if (modalBody) {
                if (radioGroup && radioGroup.parentNode === modalBody) {
                    // Вставляем перед radio-group
                    modalBody.insertBefore(messageDiv, radioGroup);
                } else {
                    // Добавляем в начало modal-body
                    modalBody.insertBefore(messageDiv, modalBody.firstChild);
                }
            }

            // Выбираем опцию full по умолчанию
            if (fullRadio) fullRadio.checked = true;
            if (selfRadio) selfRadio.checked = false;
            if (replaceCheckbox) replaceCheckbox.checked = false;

            // Скрываем поля замены
            const replaceFields = document.getElementById('replacePlayerFields');
            if (replaceFields) replaceFields.style.display = 'none';

        } else {
            // Если оба зарегистрированы - все опции доступны
            if (selfOption) {
                selfOption.style.opacity = '1';
                selfOption.style.pointerEvents = 'auto';
                selfOption.title = '';
            }

            if (replaceOption) {
                replaceOption.style.opacity = '1';
                replaceOption.style.pointerEvents = 'auto';
                replaceOption.title = '';
            }

            if (fullOption) {
                fullOption.style.opacity = '1';
                fullOption.style.pointerEvents = 'auto';
                fullOption.title = '';
            }
        }

        // Показываем/скрываем поле для замены
        const replaceOptionCheckbox = document.getElementById('cancelOptionReplace');
        const replaceFields = document.getElementById('replacePlayerFields');

        if (replaceOptionCheckbox && replaceFields) {
            // Убираем старые обработчики
            const newReplaceOption = replaceOptionCheckbox.cloneNode(true);
            replaceOptionCheckbox.parentNode.replaceChild(newReplaceOption, replaceOptionCheckbox);

            newReplaceOption.addEventListener('change', function() {
                replaceFields.style.display = this.checked ? 'block' : 'none';
            });
        }

        // Очищаем поля
        const replaceFirstName = document.getElementById('replaceFirstName');
        const replaceLastName = document.getElementById('replaceLastName');
        const replacePhone = document.getElementById('replacePhone');
        const replaceEmail = document.getElementById('replaceEmail');

        if (replaceFirstName) replaceFirstName.value = '';
        if (replaceLastName) replaceLastName.value = '';
        if (replacePhone) replacePhone.value = '';
        if (replaceEmail) replaceEmail.value = '';

        // Обработчики кнопок
        const confirmBtn = document.getElementById('doubleCancelConfirmBtn');
        const cancelBtn = document.getElementById('doubleCancelCancelBtn');

        if (confirmBtn && cancelBtn) {
            const newConfirmBtn = confirmBtn.cloneNode(true);
            const newCancelBtn = cancelBtn.cloneNode(true);
            confirmBtn.parentNode.replaceChild(newConfirmBtn, confirmBtn);
            cancelBtn.parentNode.replaceChild(newCancelBtn, cancelBtn);

            newConfirmBtn.addEventListener('click', () => handleDoubleCancellation(tournamentId));
            newCancelBtn.addEventListener('click', () => {
                toggleModalAriaHidden(modal, false);
                modal.style.display = 'none';
                modal.classList.remove('show');
            });
        }

        modal.style.display = 'block';
        modal.classList.add('show');
        toggleModalAriaHidden(modal, true);
    }

    // Функция для проверки, зарегистрирован ли партнер
    function checkIfPartnerIsRegistered(tournamentId) {
        // Находим текущего игрока в данных
        const playerId = window.currentPlayerId; // Нужно добавить это в HTML

        // Ищем регистрацию текущего игрока в этом турнире
        // В данных турниров у нас нет информации о регистрациях, поэтому делаем запрос к серверу
        return new Promise((resolve, reject) => {
            fetch(`/players/tournaments/${tournamentId}/my-registration`)
                .then(response => response.json())
                .then(data => {
                    // Если есть partnerId - партнер зарегистрирован
                    // Если есть partnerFirstName но нет partnerId - партнер не зарегистрирован
                    const isRegistered = data.partnerId != null;
                    console.log('🔍 Проверка партнера:', isRegistered ? 'зарегистрирован' : 'не зарегистрирован');
                    resolve(isRegistered);
                })
                .catch(error => {
                    console.error('Ошибка при проверке партнера:', error);
                    resolve(false); // По умолчанию считаем что не зарегистрирован
                });
        });
    }

    // Обработка отмены в парном турнире
    async function handleDoubleCancellation(tournamentId) {
        const cancelOptionElement = document.querySelector('input[name="cancelOption"]:checked');
        if (!cancelOptionElement) {
            showResultModal('error', t('dashboard.error.select_option'));
            return;
        }

        const cancelOption = cancelOptionElement.value;
        const registrationId = document.getElementById('doubleCancelRegistrationId').value;
        const reason = document.getElementById('cancelReason')?.value || '';

        const button = document.querySelector(`.btn-cancel[data-tournament-id="${tournamentId}"]`);
        if (button) {
            button.disabled = true;
            button.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('common.processing')}`;
        }

        try {
            let url = `/players/tournaments/${tournamentId}/cancel-double?option=${cancelOption}`;
            if (reason) url += `&reason=${encodeURIComponent(reason)}`;

            // Если выбрана замена, добавляем данные нового игрока
            if (cancelOption === 'replace') {
                const replaceData = {
                    firstName: document.getElementById('replaceFirstName').value.trim(),
                    lastName: document.getElementById('replaceLastName').value.trim(),
                    phone: document.getElementById('replacePhone').value.trim(),
                    email: document.getElementById('replaceEmail').value.trim() || null
                };

                if ((window.PlayerNames && !window.PlayerNames.validate(document.getElementById('replaceFirstName'), document.getElementById('replaceLastName'))) || !replaceData.firstName || !replaceData.lastName || !replaceData.phone) {
                    showResultModal('error', t('dashboard.error.complete_player'));
                    if (button) {
                        button.disabled = false;
                        button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('common.cancel')}`;
                    }
                    return;
                }

                url += `&replaceData=${encodeURIComponent(JSON.stringify(replaceData))}`;
            }

            const data = cancelOption === 'full' ? await window.PairTerms.cancel(tournamentId)
                : await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' } })
                    .then(response => response.json());
            if (!data) {
                if (button) {
                    button.disabled = false;
                    button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('common.cancel')}`;
                }
                return;
            }

            if (data.success) {
                // Закрываем модальное окно
                const modal = document.getElementById('doubleCancelModal');
                if (modal) {
                    modal.style.display = 'none';
                    modal.classList.remove('show');
                }

                // Показываем сообщение об успехе
                const cancelMsg = cancelOption === 'self' ? t('dashboard.success.cancel_self')
                    : cancelOption === 'replace' ? t('dashboard.success.cancel_replace')
                    : t('dashboard.success.cancel_full');
                showResultModal('success', cancelMsg);

                // ИСПРАВЛЕНО: Принудительная перезагрузка страницы через 1 секунду
                setTimeout(() => {
                    window.location.reload();
                }, 1000);
            } else {
                showResultModal('error', data.fieldErrors?.[0]?.message || data.message || data.detail || t('details.error.process'));
                if (button) {
                    button.disabled = false;
                    button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('common.cancel')}`;
                }
            }
        } catch (error) {
            console.error('Error cancelling:', error);
            showResultModal('error', t('details.error.process'));
            if (button) {
                button.disabled = false;
                button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('common.cancel')}`;
            }
        }
    }

    // Функция для создания элемента карточки турнира
    function createTournamentCardElement(tournament) {
        const card = document.createElement('div');
        card.className = `torneo-card ${myTournamentIds.has(tournament.id) ? 'my-tournament' : ''}`;
        card.dataset.tournamentId = tournament.id;
        card.dataset.tournamentType = tournament.tipo;

        const isMyTournament = myTournamentIds.has(tournament.id);
        const myTournamentBadge = isMyTournament ?
            `<span class="my-tournament-badge"><i class="fas fa-check-circle"></i> ${t('dashboard.card.inscrito')}</span>` : '';

        // Форматируем дату
        const fechaArray = tournament.fechaInicio;
        const fechaStr = Array.isArray(fechaArray) ?
            `${fechaArray[2]}/${fechaArray[1]}/${fechaArray[0]}` :
            tournament.fechaInicio || '';

        // Форматируем время
        const horaArray = tournament.horaInicio;
        const horaStr = Array.isArray(horaArray) ?
            `${horaArray[0]}:${horaArray[1].toString().padStart(2, '0')}` :
            tournament.horaInicio || '';

        // Определяем статус регистрации
        const registrationText = tournament.inscritosActuales >= tournament.cupoMax ?
            t('dashboard.card.btn.waitlist') : t('dashboard.card.btn.register');

        // Получаем отображаемые тексты
        const generoDisplay = displayMaps.genero[tournament.generoFormato] || tournament.generoFormato || 'N/A';
        const nivelDisplay = tournament.categoriaNivel === 'TODOS'
            ? t('enum.nivel.todos') : (tournament.categoriaNivel || 'N/A').replace('C4_C3', 'C4/C3');
        const tipoDisplay = displayMaps.tipo[tournament.tipo] || tournament.tipo || 'N/A';
        // Заголовок карточки — формат мероприятия (как на главной странице, home.js),
        // а не автогенерированное название турнира, дублирующее пол/категорию.
        const modalidadDisplay = tournament.modalidad === 'DOBLES'
            ? t('card.modalidad.doubles')
            : t('card.modalidad.individual');

        // Определяем текст для количества участников
        const participantsText = tournament.modalidad === 'DOBLES' ? t('card.capacity.spots') : t('card.capacity.players');

        // Формируем адрес клуба, если он есть
        const clubAddress = tournament.clubDireccion ?
            `<span class="club-address">${escapeHtml(tournament.clubDireccion)}</span>` : '';

        card.innerHTML = `
        <div class="torneo-card-header">
            <span class="torneo-badge">${generoDisplay}</span>
            <span class="torneo-badge torneo-badge-level">${nivelDisplay}</span>
        </div>
        <div class="torneo-card-body">
            <h3 class="torneo-title">${tipoDisplay}</h3>
            <p class="tournament-modalidad">${modalidadDisplay}</p>
            ${myTournamentBadge}
            <div class="torneo-info">
                <div class="torneo-info-item">
                    <i class="fas fa-calendar-alt"></i>
                    <span>${fechaStr} ${horaStr}</span>
                </div>
                <div class="torneo-info-item">
                    <i class="fas fa-map-marker-alt"></i>
                    <div class="club-info">
                        <span class="club-name">${escapeHtml(tournament.clubNombre || t('card.club.unknown'))}</span>
                        ${clubAddress}
                    </div>
                </div>
                <div class="torneo-info-item">
                    <i class="fas fa-users"></i>
                    <span>${tournament.inscritosActuales || 0}/${tournament.cupoMax || 0} ${participantsText}</span>
                </div>
                <div class="torneo-info-item">
                    <i class="fas fa-tag"></i>
                    <span>${tournament.precio || 0} ${tournament.moneda || ''}</span>
                </div>
            </div>
            <div class="torneo-footer">
                ${isTournamentStarted(tournament) ? `
    <span class="btn btn-small" style="background:#e9ecef; color:#6c757d; cursor:default; pointer-events:none;">
        <i class="fas fa-lock"></i> ${t('dashboard.card.torneo_iniciado')}
    </span>
` : !isMyTournament ? `
    <button class="btn btn-primary btn-small btn-register" data-registration-intent="${tournament.id}"
            data-tournament-id="${tournament.id}"
            data-tournament-name="${escapeHtml(window.PadelLevels.eventName(tournament.nombre))}">
        <i class="fas fa-plus-circle"></i>
        <span>${registrationText}</span>
    </button>
` : `
    <button class="btn btn-outline btn-small btn-cancel"
            data-tournament-id="${tournament.id}"
            data-tournament-name="${escapeHtml(window.PadelLevels.eventName(tournament.nombre))}">
        <i class="fas fa-times-circle"></i> ${t('common.cancel')}
    </button>
`}
    <a href="/torneo/${tournament.id}" class="btn btn-outline btn-small">
        <i class="fas fa-info-circle"></i> ${t('card.btn.details')}
    </a>
            </div>
        </div>
    `;

        // Добавляем обработчики для кнопок
        const registerBtn = card.querySelector('.btn-register');
        if (registerBtn) {
            registerBtn.addEventListener('click', handleRegistration);
        }

        if (isMyTournament && currentTab !== 'historial' && tournament.tipo === 'AMERICANO_TEAMS' && !isTournamentStarted(tournament)) {
            const terms = document.createElement('button');
            terms.type = 'button';
            terms.className = 'btn btn-outline btn-small';
            terms.textContent = t('pair_terms.title');
            if (cardActions) terms.dataset.eventTerms = '';
            terms.addEventListener('click', async () => {
                terms.disabled = true;
                try {
                    await window.PairTerms.reviewCurrent(tournament.id);
                } catch (error) {
                    showResultModal('error', error.message);
                } finally {
                    terms.disabled = false;
                }
            });
            const replacement = document.createElement('button');
            replacement.type = 'button';
            replacement.className = 'btn btn-outline btn-small';
            replacement.style.display = 'none';
            if (cardActions) replacement.dataset.eventPartner = '';
            card.querySelector('.btn-cancel')?.before(terms, replacement);
            window.PairTerms.bindPartnerReplacement(replacement, tournament.id, true, Boolean(cardActions), cardActions?.registration(tournament));
        }
        const cancelBtn = card.querySelector('.btn-cancel');
        if (cancelBtn) {
            if (tournament.tipo === 'AMERICANO_TEAMS') cancelBtn.textContent = t('pair_exit.action');
            cancelBtn.addEventListener('click', handleCancellation);
        }

        cardActions?.decorate(card, tournament, currentTab === 'historial');
        return card;
    }

    // Функция для обновления данных турниров с сервера
    async function refreshTournamentData() {
        try {
            console.log('🔄 Обновляем данные турниров с сервера...');
            const response = await fetch('/api/tournaments/active');
            if (response.ok) {
                const data = await response.json();

                // Обновляем глобальные данные
                window.tournamentData = data;

                // Обновляем локальные переменные
                tournaments.length = 0;
                tournaments.push(...data);

                // Обновляем уникальные значения для отладки
                const uniqueNiveles = [...new Set(tournaments.map(t => t.categoriaNivel))];
                console.log('📊 Обновленные уникальные значения уровней:', uniqueNiveles);

                console.log('✅ Данные турниров обновлены:', tournaments.length);
            } else {
                console.error('❌ Ошибка при обновлении данных:', response.status);
            }
        } catch (error) {
            console.error('❌ Ошибка при обновлении данных:', error);
        }
    }

    // Функция для правильного управления aria-hidden при открытии/закрытии модалок
    function toggleModalAriaHidden(modal, isOpen) {
        if (!modal) return;

        if (isOpen) {
            // При открытии - убираем aria-hidden
            modal.removeAttribute('aria-hidden');
            // Не устанавливаем фокус на кнопку, чтобы избежать конфликтов
        } else {
            // При закрытии - добавляем aria-hidden обратно
            modal.setAttribute('aria-hidden', 'true');
        }
    }


    async function openTeamCancellation(tournamentId, button) {
        if (button?.disabled) return;
        if (button) button.disabled = true;
        try {
            if (await window.PairTerms.withdraw(tournamentId)) window.location.reload();
        } catch (error) {
            showResultModal('error', error.message);
        } finally {
            if (button) button.disabled = false;
        }
    }

    // Обработчик отмены регистрации
    async function handleCancellation(event) {
        const button = event.currentTarget;
        const tournamentId = button.dataset.tournamentId;
        const tournamentName = button.dataset.tournamentName;

        // Находим турнир в данных
        const tournament = tournaments.find(t => t.id === parseInt(tournamentId));
        const isDoubles = tournament?.modalidad === 'DOBLES';

        if (isDoubles && tournament.tipo === 'AMERICANO_TEAMS') {
            await openTeamCancellation(tournamentId, button);
            return;
        }
        if (isDoubles) {
            // Для парных турниров - специальное модальное окно
            showDoubleCancellationModal(tournamentId, tournamentName, null);
            return;
        }

        // Для одиночных - простое подтверждение
        showConfirmModal(
            t('details.btn.cancel_registration'),
            t('dashboard.confirm.cancel', tournamentName),
            async () => {
                button.disabled = true;
                button.innerHTML = `<i class="fas fa-spinner fa-spin"></i> ${t('common.processing')}`;

                try {
                    const response = await fetch(`/players/tournaments/${tournamentId}/cancel`, {
                        method: 'POST',
                        headers: {
                            'Content-Type': 'application/json',
                        }
                    });

                    const data = await response.json();

                    if (data.success) {
                        showResultModal('success', t('details.success.cancelled'));

                        // ИСПРАВЛЕНО: Принудительная перезагрузка страницы через 1 секунду
                        setTimeout(() => {
                            window.location.reload();
                        }, 1000);
                    } else {
                        showResultModal('error', data.fieldErrors?.[0]?.message || data.message || data.detail || t('details.error.process'));
                        button.disabled = false;
                        button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('common.cancel')}`;
                    }
                } catch (error) {
                    console.error('Error cancelling:', error);
                    showResultModal('error', t('details.error.process'));
                    button.disabled = false;
                    button.innerHTML = `<i class="fas fa-times-circle"></i> ${t('common.cancel')}`;
                }
            }
        );
    }

    // Функция для безопасного экранирования HTML
    function escapeHtml(text) {
        if (!text) return '';
        const div = document.createElement('div');
        div.textContent = text;
        return div.innerHTML;
    }

    // Инициализация — показываем вкладку "Mis torneos" по умолчанию
    filteredTournaments = getTabBaseList();
    updateTabCounts();
    renderTournaments();
    cardActions?.load();

    const pairToCancel = Number(new URLSearchParams(window.location.search).get('cancelPair'));
    const pairTournament = [...tournaments, ...historicalTournaments]
        .find(t => t.id === pairToCancel && t.modalidad === 'DOBLES' && myTournamentIds.has(t.id));
    if (pairTournament?.tipo === 'AMERICANO_TEAMS') {
        openTeamCancellation(pairToCancel, torneosGrid?.querySelector('.btn-cancel[data-tournament-id="' + pairToCancel + '"]'));
    } else if (pairTournament) {
        showDoubleCancellationModal(String(pairToCancel), pairTournament.nombre, null);
    }

    // Автоматически обновляем список каждые 30 секунд (опционально)
    setInterval(() => {
        // Можно добавить логику для обновления данных с сервера
        console.log('Auto-refresh not implemented');
    }, 30000);
});
