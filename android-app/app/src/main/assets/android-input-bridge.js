(function () {
    if (window.__apkSolidcraftBridgeLoaded) return;
    window.__apkSolidcraftBridgeLoaded = true;

    // =========================================================================
    // 1) Sticky Modifiers + Temporary Nav Shift
    //    Patched on prototypes so eframe, egui, and SolidCraft pointer_stream
    //    all observe held modifiers consistently.
    // =========================================================================
    const modState = { ctrl: false, alt: false, shift: false };
    let navForceShift = false;
    let touchMode = 'select'; // 'select' | 'orbit' | 'pan' | 'zoom' | 'right'
    let palmRejectionEnabled = true;
    let pendingViewTool = null;

    function patchModifierGetter(proto, prop, stateKey) {
        if (!proto) return;
        const desc = Object.getOwnPropertyDescriptor(proto, prop);
        if (!desc || !desc.get) return;
        const origGet = desc.get;
        Object.defineProperty(proto, prop, {
            configurable: true,
            enumerable: desc.enumerable,
            get: function () {
                if (stateKey === 'shift' && (this.__apkForceShift || navForceShift)) return true;
                return Boolean(modState[stateKey] || origGet.call(this));
            }
        });
    }

    // MouseEvent covers PointerEvent and WheelEvent as well
    patchModifierGetter(MouseEvent.prototype, 'ctrlKey', 'ctrl');
    patchModifierGetter(MouseEvent.prototype, 'altKey', 'alt');
    patchModifierGetter(MouseEvent.prototype, 'shiftKey', 'shift');
    patchModifierGetter(KeyboardEvent.prototype, 'ctrlKey', 'ctrl');
    patchModifierGetter(KeyboardEvent.prototype, 'altKey', 'alt');
    patchModifierGetter(KeyboardEvent.prototype, 'shiftKey', 'shift');
    if (typeof TouchEvent !== 'undefined') {
        patchModifierGetter(TouchEvent.prototype, 'ctrlKey', 'ctrl');
        patchModifierGetter(TouchEvent.prototype, 'altKey', 'alt');
        patchModifierGetter(TouchEvent.prototype, 'shiftKey', 'shift');
    }

    // =========================================================================
    // 2) Keyboard & Dimension Input Injection
    //    eframe 0.37 listens for keydown/keyup on #solidcraft_canvas.
    // =========================================================================
    function getCanvas(target) {
        if (target && (target.id === 'solidcraft_canvas' || target.tagName === 'CANVAS')) {
            return target;
        }
        return document.getElementById('solidcraft_canvas') || document.querySelector('canvas');
    }

    function isCanvasTarget(target) {
        return target && (target.id === 'solidcraft_canvas' || target.tagName === 'CANVAS');
    }

    function getKeyTarget() {
        const active = document.activeElement;
        if (active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA')) {
            return active;
        }
        return getCanvas(null) || document.body;
    }

    function dispatchKeyEvent(type, key, code, keyCode, ctrl, alt, shift, explicitTarget) {
        const target = explicitTarget || getKeyTarget();
        if (!target) return;
        const ev = new KeyboardEvent(type, {
            key: key,
            code: code,
            keyCode: keyCode,
            which: keyCode,
            ctrlKey: Boolean(ctrl || modState.ctrl),
            altKey: Boolean(alt || modState.alt),
            shiftKey: Boolean(shift || modState.shift || navForceShift),
            bubbles: true,
            cancelable: true,
            composed: true
        });
        target.dispatchEvent(ev);
    }

    function charToKeyInfo(ch) {
        if (ch >= '0' && ch <= '9') {
            return { key: ch, code: 'Digit' + ch, keyCode: ch.charCodeAt(0), shift: false };
        }
        if (ch >= 'a' && ch <= 'z') {
            return { key: ch, code: 'Key' + ch.toUpperCase(), keyCode: ch.toUpperCase().charCodeAt(0), shift: false };
        }
        if (ch >= 'A' && ch <= 'Z') {
            return { key: ch, code: 'Key' + ch, keyCode: ch.charCodeAt(0), shift: true };
        }
        const map = {
            '.': { key: '.', code: 'Period', keyCode: 190, shift: false },
            ',': { key: ',', code: 'Comma', keyCode: 188, shift: false },
            '-': { key: '-', code: 'Minus', keyCode: 189, shift: false },
            '+': { key: '+', code: 'Equal', keyCode: 187, shift: true },
            '=': { key: '=', code: 'Equal', keyCode: 187, shift: false },
            '*': { key: '*', code: 'Digit8', keyCode: 56, shift: true },
            '/': { key: '/', code: 'Slash', keyCode: 191, shift: false },
            '(': { key: '(', code: 'Digit9', keyCode: 57, shift: true },
            ')': { key: ')', code: 'Digit0', keyCode: 48, shift: true },
            ' ': { key: ' ', code: 'Space', keyCode: 32, shift: false },
            '_': { key: '_', code: 'Minus', keyCode: 189, shift: true }
        };
        return map[ch] || { key: ch, code: '', keyCode: ch.charCodeAt(0), shift: false };
    }

    window.__apkSetModifier = function (name, active) {
        const next = Boolean(active);
        if (modState[name] === next) return;
        const keyMap = {
            ctrl: { key: 'Control', code: 'ControlLeft', keyCode: 17 },
            alt: { key: 'Alt', code: 'AltLeft', keyCode: 18 },
            shift: { key: 'Shift', code: 'ShiftLeft', keyCode: 16 }
        };
        const info = keyMap[name];
        if (!info) return;
        modState[name] = next;
        dispatchKeyEvent(
            next ? 'keydown' : 'keyup',
            info.key,
            info.code,
            info.keyCode,
            name === 'ctrl' && next,
            name === 'alt' && next,
            name === 'shift' && next
        );
    };

    window.__apkDispatchKey = function (key, code, keyCode, ctrl, alt, shift) {
        dispatchKeyEvent('keydown', key, code, keyCode, !!ctrl, !!alt, !!shift);
        dispatchKeyEvent('keyup', key, code, keyCode, !!ctrl, !!alt, !!shift);
    };

    window.__apkPressPcKey = function (key, code, keyCode, printable) {
        if (!printable || modState.ctrl || modState.alt) {
            dispatchKeyEvent('keydown', key, code, keyCode, false, false, false);
            dispatchKeyEvent('keyup', key, code, keyCode, false, false, false);
            return;
        }
        const ch = String(key);
        const active = document.activeElement;
        const isInput = active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA');
        if (isInput) {
            active.value = (active.value || '') + ch;
            active.dispatchEvent(new InputEvent('input', {
                data: ch,
                inputType: 'insertText',
                bubbles: true,
                cancelable: false
            }));
        } else {
            dispatchKeyEvent('keydown', ch, code, keyCode, false, false, modState.shift);
            dispatchKeyEvent('keyup', ch, code, keyCode, false, false, modState.shift);
        }
    };

    function sendSingleChar(ch) {
        const active = document.activeElement;
        const isInput = active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA');
        if (isInput) {
            active.value = (active.value || '') + ch;
            active.dispatchEvent(new InputEvent('input', {
                data: ch,
                inputType: 'insertText',
                bubbles: true,
                cancelable: false
            }));
        } else {
            const info = charToKeyInfo(ch);
            dispatchKeyEvent('keydown', info.key, info.code, info.keyCode, false, false, info.shift);
            dispatchKeyEvent('keyup', info.key, info.code, info.keyCode, false, false, info.shift);
        }
    }

    window.__apkTypeText = function (text) {
        if (!text) return;
        const chars = Array.from(String(text));
        if (chars.length === 1) {
            sendSingleChar(chars[0]);
            return;
        }
        const active = document.activeElement;
        const isInput = active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA');
        if (isInput) {
            active.value = (active.value || '') + text;
            active.dispatchEvent(new InputEvent('input', {
                data: text,
                inputType: 'insertText',
                bubbles: true,
                cancelable: false
            }));
            return;
        }
        let i = 0;
        const step = function () {
            if (i >= chars.length) return;
            sendSingleChar(chars[i++]);
            if (i < chars.length) setTimeout(step, 18);
        };
        step();
    };

    // =========================================================================
    // 3) Native SolidCraft Touch Modes via window.solidcraft.execute("view.tool")
    //    Leaves ALL normal finger touches, UI toolbars, menus, selection, and
    //    2-finger pinch/zoom 100% native inside eframe & SolidCraft!
    // =========================================================================
    function modeToViewTool(mode) {
        if (mode === 'orbit' || mode === 'pan' || mode === 'zoom') {
            return mode;
        }
        return 'none';
    }

    let retryTimer = null;
    function schedulePendingToolRetry() {
        if (retryTimer !== null) return;
        retryTimer = setInterval(function () {
            if (pendingViewTool === null) {
                clearInterval(retryTimer);
                retryTimer = null;
                return;
            }
            if (window.solidcraft && typeof window.solidcraft.execute === 'function') {
                const tool = pendingViewTool;
                pendingViewTool = null;
                clearInterval(retryTimer);
                retryTimer = null;
                try {
                    Promise.resolve(window.solidcraft.execute('view.tool', { tool: tool })).catch(function () {});
                } catch (err) {}
            }
        }, 250);
    }

    function applyNativeViewTool(mode) {
        const tool = modeToViewTool(mode);
        if (window.solidcraft && typeof window.solidcraft.execute === 'function') {
            pendingViewTool = null;
            try {
                Promise.resolve(window.solidcraft.execute('view.tool', { tool: tool })).catch(function () {});
            } catch (err) {}
        } else {
            pendingViewTool = tool;
            schedulePendingToolRetry();
        }
    }

    window.addEventListener('TrunkApplicationStarted', function () {
        if (pendingViewTool !== null) {
            const tool = pendingViewTool;
            pendingViewTool = null;
            setTimeout(function () {
                applyNativeViewTool(tool === 'none' ? 'select' : tool);
            }, 350);
        }
    });

    window.__apkSetTouchMode = function (mode) {
        touchMode = mode || 'select';
        applyNativeViewTool(touchMode);
    };

    window.__apkSetPalmRejection = function (enabled) {
        palmRejectionEnabled = Boolean(enabled);
    };

    let penBarrelFromAndroid = false;
    window.__apkSetPenBarrel = function (held) {
        penBarrelFromAndroid = Boolean(held);
    };

    window.__apkSyncState = function (ctrl, shift, alt, mode, palmReject) {
        modState.ctrl = Boolean(ctrl);
        modState.shift = Boolean(shift);
        modState.alt = Boolean(alt);
        touchMode = mode || 'select';
        if (typeof palmReject === 'boolean') palmRejectionEnabled = palmReject;
        applyNativeViewTool(touchMode);
    };

    // =========================================================================
    // 4) Minimal Event Helpers (for one-shot Right-Click & S Pen only)
    // =========================================================================
    let lastSyntheticMouseMoveMs = 0;

    function dispatchMouseMove(canvas, coords, buttons, forceShift) {
        if (!canvas) return;
        lastSyntheticMouseMoveMs = performance.now();
        const ev = new MouseEvent('mousemove', {
            button: 0,
            buttons: buttons,
            clientX: coords.clientX,
            clientY: coords.clientY,
            screenX: coords.screenX || coords.clientX,
            screenY: coords.screenY || coords.clientY,
            ctrlKey: modState.ctrl,
            altKey: modState.alt,
            shiftKey: Boolean(forceShift || navForceShift || modState.shift),
            view: window,
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ev.__apkSynthetic = true;
        if (forceShift) ev.__apkForceShift = true;
        canvas.dispatchEvent(ev);
    }

    function dispatchPointer(canvas, type, coords, button, buttons, forceShift) {
        if (!canvas) return;
        const ev = new PointerEvent(type, {
            pointerId: 1,
            pointerType: 'mouse',
            isPrimary: true,
            button: button,
            buttons: buttons,
            clientX: coords.clientX,
            clientY: coords.clientY,
            screenX: coords.screenX || coords.clientX,
            screenY: coords.screenY || coords.clientY,
            ctrlKey: modState.ctrl,
            altKey: modState.alt,
            shiftKey: Boolean(forceShift || navForceShift || modState.shift),
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ev.__apkSynthetic = true;
        if (forceShift) ev.__apkForceShift = true;
        canvas.dispatchEvent(ev);
    }

    function dispatchContextMenu(canvas, coords) {
        if (!canvas) return;
        const ctxEv = new MouseEvent('contextmenu', {
            button: 2,
            buttons: 0,
            clientX: coords.clientX,
            clientY: coords.clientY,
            screenX: coords.screenX || coords.clientX,
            screenY: coords.screenY || coords.clientY,
            view: window,
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ctxEv.__apkSynthetic = true;
        canvas.dispatchEvent(ctxEv);
    }

    // Only suppress delayed browser compatibility mousemove right after synthetic mousemove
    window.addEventListener('mousemove', function (e) {
        if (e.__apkSynthetic || !isCanvasTarget(e.target)) return;
        if (performance.now() - lastSyntheticMouseMoveMs < 200) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, true);

    // =========================================================================
    // 5) One-Shot Right-Click & S Pen (Galaxy S23 Ultra) Handler
    //    KEY FIX: suppressTouchUntilEnd / suppressPenTouchUntilEnd are cleared
    //    ONLY inside touchend/touchcancel (plus safety timeout), so Chromium's
    //    touchend fired AFTER pointerup NEVER leaks into eframe!
    // =========================================================================
    let rightClickPointerId = null;
    let suppressTouchUntilEnd = false;
    let touchSafetyTimer = null;

    let lastPenTimeMs = -10000;
    let penDown = false;
    let suppressPenTouchUntilEnd = false;
    let penSafetyTimer = null;
    let penBarrelSession = null; // { startX, startY, screenX, screenY, orbiting, canvas }

    function armTouchSafetyClear(ms) {
        if (touchSafetyTimer !== null) clearTimeout(touchSafetyTimer);
        touchSafetyTimer = setTimeout(function () {
            suppressTouchUntilEnd = false;
            touchSafetyTimer = null;
        }, ms);
    }

    function armPenSafetyClear(ms) {
        if (penSafetyTimer !== null) clearTimeout(penSafetyTimer);
        penSafetyTimer = setTimeout(function () {
            suppressPenTouchUntilEnd = false;
            penSafetyTimer = null;
        }, ms);
    }

    function shouldBlockTouchEvent(e) {
        if (suppressPenTouchUntilEnd || penDown) return true;
        if (suppressTouchUntilEnd || rightClickPointerId !== null) return true;
        if (e.touches.length === 1 && (performance.now() - lastPenTimeMs < 60)) return true;
        return false;
    }

    function handleTouchCapture(e) {
        if (!isCanvasTarget(e.target)) return;
        if (!shouldBlockTouchEvent(e)) return;

        e.preventDefault();
        e.stopImmediatePropagation();

        if ((e.type === 'touchend' || e.type === 'touchcancel') && e.touches.length === 0) {
            if (penSafetyTimer !== null) { clearTimeout(penSafetyTimer); penSafetyTimer = null; }
            if (touchSafetyTimer !== null) { clearTimeout(touchSafetyTimer); touchSafetyTimer = null; }
            suppressPenTouchUntilEnd = false;
            suppressTouchUntilEnd = false;
        }
    }

    window.addEventListener('touchstart', handleTouchCapture, { capture: true, passive: false });
    window.addEventListener('touchmove', handleTouchCapture, { capture: true, passive: false });
    window.addEventListener('touchend', handleTouchCapture, { capture: true, passive: false });
    window.addEventListener('touchcancel', handleTouchCapture, { capture: true, passive: false });

    function beginBarrelOrbit(canvas, coords) {
        navForceShift = true;
        dispatchKeyEvent('keydown', 'Shift', 'ShiftLeft', 16, false, false, true, canvas);
        dispatchMouseMove(canvas, coords, 0, true);
        dispatchPointer(canvas, 'pointerdown', coords, 1, 4, true);
    }

    function moveBarrelOrbit(canvas, coords) {
        dispatchPointer(canvas, 'pointermove', coords, -1, 4, true);
        dispatchMouseMove(canvas, coords, 4, true);
    }

    function endBarrelOrbit(canvas, coords) {
        dispatchPointer(canvas, 'pointerup', coords, 1, 0, true);
        navForceShift = false;
        if (!modState.shift) {
            dispatchKeyEvent('keyup', 'Shift', 'ShiftLeft', 16, false, false, false, canvas);
        }
    }

    window.addEventListener('pointerdown', function (e) {
        if (e.__apkSynthetic || !isCanvasTarget(e.target)) return;
        const canvas = e.target;

        // ---- S Pen (Galaxy S23 Ultra) ----
        if (e.pointerType === 'pen') {
            lastPenTimeMs = performance.now();
            penDown = true;
            suppressPenTouchUntilEnd = true;
            if (penSafetyTimer !== null) { clearTimeout(penSafetyTimer); penSafetyTimer = null; }

            const isBarrel = penBarrelFromAndroid ||
                (e.buttons & 2) !== 0 ||
                (e.buttons & 32) !== 0 ||
                e.button === 2 ||
                e.button === 5;

            if (isBarrel) {
                e.preventDefault();
                e.stopImmediatePropagation();
                penBarrelSession = {
                    startX: e.clientX,
                    startY: e.clientY,
                    screenX: e.screenX,
                    screenY: e.screenY,
                    orbiting: false,
                    canvas: canvas
                };
                return;
            }

            // Normal S Pen tip: let native PointerEvent pass to BOTH pointer_stream.rs
            // AND eframe's install_pointerdown (no duplicate mousedown!).
            return;
        }

        // ---- Finger / Palm Touch ----
        if (e.pointerType !== 'touch') return;

        // JS-layer Palm Rejection when S Pen is active
        if (palmRejectionEnabled && (penDown || suppressPenTouchUntilEnd || (performance.now() - lastPenTimeMs < 450))) {
            suppressTouchUntilEnd = true;
            armTouchSafetyClear(400);
            e.preventDefault();
            e.stopImmediatePropagation();
            return;
        }

        // One-shot Right-Click mode ONLY; all other modes stay 100% native!
        if (touchMode === 'right' && e.isPrimary) {
            rightClickPointerId = e.pointerId;
            suppressTouchUntilEnd = true;
            if (touchSafetyTimer !== null) { clearTimeout(touchSafetyTimer); touchSafetyTimer = null; }
            e.preventDefault();
            e.stopImmediatePropagation();
            dispatchMouseMove(canvas, e, 0, false);
            dispatchPointer(canvas, 'pointerdown', e, 2, 2, false);
        }
    }, true);

    window.addEventListener('pointermove', function (e) {
        if (e.__apkSynthetic) return;

        // ---- S Pen ----
        if (e.pointerType === 'pen' && (isCanvasTarget(e.target) || penDown || penBarrelSession)) {
            lastPenTimeMs = performance.now();
            const canvas = getCanvas(e.target);

            if (penBarrelSession) {
                e.preventDefault();
                e.stopImmediatePropagation();
                if (!penBarrelSession.orbiting) {
                    const dx = e.clientX - penBarrelSession.startX;
                    const dy = e.clientY - penBarrelSession.startY;
                    if (dx * dx + dy * dy > 36) {
                        penBarrelSession.orbiting = true;
                        beginBarrelOrbit(penBarrelSession.canvas, {
                            clientX: penBarrelSession.startX,
                            clientY: penBarrelSession.startY,
                            screenX: penBarrelSession.screenX,
                            screenY: penBarrelSession.screenY
                        });
                        moveBarrelOrbit(penBarrelSession.canvas, e);
                    }
                } else {
                    moveBarrelOrbit(penBarrelSession.canvas, e);
                }
                return;
            }

            if (e.buttons === 0) {
                // Air View hover: mirror mousemove so edges/faces highlight & snaps show
                dispatchMouseMove(canvas, e, 0, false);
            } else if ((e.buttons & 1) !== 0) {
                // S Pen dragging: mirror mousemove so eframe tracks tip smoothly when TouchEvents are blocked
                dispatchMouseMove(canvas, e, 1, false);
            }
            return;
        }

        // ---- One-shot Right-Click pointermove ----
        if (rightClickPointerId !== null && e.pointerId === rightClickPointerId) {
            e.preventDefault();
            e.stopImmediatePropagation();
            dispatchPointer(getCanvas(e.target), 'pointermove', e, -1, 2, false);
            dispatchMouseMove(getCanvas(e.target), e, 2, false);
        }
    }, true);

    function endPointer(e) {
        if (e.__apkSynthetic) return;

        // ---- S Pen ----
        if (e.pointerType === 'pen' && (penDown || penBarrelSession || isCanvasTarget(e.target))) {
            lastPenTimeMs = performance.now();
            armPenSafetyClear(250);

            if (penBarrelSession) {
                e.preventDefault();
                e.stopImmediatePropagation();
                const session = penBarrelSession;
                penBarrelSession = null;
                penDown = false;
                if (session.orbiting) {
                    endBarrelOrbit(session.canvas, e);
                } else {
                    dispatchMouseMove(session.canvas, e, 0, false);
                    dispatchPointer(session.canvas, 'pointerdown', e, 2, 2, false);
                    dispatchPointer(session.canvas, 'pointerup', e, 2, 0, false);
                    dispatchContextMenu(session.canvas, e);
                }
                return;
            }

            if (penDown) {
                penDown = false;
                // Let native pointerup pass directly to eframe's install_pointerup!
            }
            return;
        }

        // ---- One-shot Right-Click pointerup/cancel ----
        if (rightClickPointerId !== null && e.pointerId === rightClickPointerId) {
            e.preventDefault();
            e.stopImmediatePropagation();
            rightClickPointerId = null;
            armTouchSafetyClear(400);
            const canvas = getCanvas(e.target);
            dispatchPointer(canvas, 'pointerup', e, 2, 0, false);
            dispatchContextMenu(canvas, e);
            touchMode = 'select';
            if (window.AndroidBridge && window.AndroidBridge.onTouchModeChanged) {
                window.AndroidBridge.onTouchModeChanged('select');
            }
        }
    }

    window.addEventListener('pointerup', endPointer, true);
    window.addEventListener('pointercancel', endPointer, true);

    // =========================================================================
    // 6) Blob / Data File Export Bridge to Android Storage Access Framework
    // =========================================================================
    const origClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
        try {
            const href = this.getAttribute('href') || '';
            const download = this.getAttribute('download');
            if (download !== null && (href.startsWith('blob:') || href.startsWith('data:'))) {
                const filename = download || 'solidcraft-export.bin';
                fetch(href)
                    .then(function (r) { return r.blob(); })
                    .then(function (blob) {
                        const reader = new FileReader();
                        reader.onloadend = function () {
                            const res = String(reader.result || '');
                            const idx = res.indexOf(',');
                            const b64 = idx >= 0 ? res.slice(idx + 1) : res;
                            if (window.AndroidBridge && window.AndroidBridge.exportFile) {
                                window.AndroidBridge.exportFile(filename, blob.type || 'application/octet-stream', b64);
                            }
                        };
                        reader.readAsDataURL(blob);
                    })
                    .catch(function () { origClick.apply(this, arguments); });
                return;
            }
        } catch (err) {}
        return origClick.apply(this, arguments);
    };
})();
