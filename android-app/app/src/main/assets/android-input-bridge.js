(function () {
    if (window.__apkSolidcraftBridgeLoaded) return;
    window.__apkSolidcraftBridgeLoaded = true;

    // =========================================================================
    // 1) Sticky Modifier State (Ctrl / Alt / Shift) patched at prototype level
    //    so eframe, egui, and SolidCraft pointer_stream all see held modifiers.
    // =========================================================================
    const modState = { ctrl: false, alt: false, shift: false };
    let touchMode = 'select'; // 'select' | 'orbit' | 'pan' | 'right'

    function patchModifierGetter(proto, prop, stateKey) {
        if (!proto) return;
        const desc = Object.getOwnPropertyDescriptor(proto, prop);
        if (!desc || !desc.get) return;
        const origGet = desc.get;
        Object.defineProperty(proto, prop, {
            configurable: true,
            enumerable: desc.enumerable,
            get: function () {
                if (this.__apkForceShift && stateKey === 'shift') return true;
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
    // 2) Keyboard & Dimension Input Injection (works without touching canvas)
    // =========================================================================
    function getKeyTarget() {
        const active = document.activeElement;
        if (active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA')) {
            return active;
        }
        return document.getElementById('solidcraft_canvas') || document.querySelector('canvas') || window;
    }

    function dispatchKeyEvent(type, key, code, keyCode, ctrl, alt, shift) {
        const target = getKeyTarget();
        const ev = new KeyboardEvent(type, {
            key: key,
            code: code,
            keyCode: keyCode,
            which: keyCode,
            ctrlKey: Boolean(ctrl || modState.ctrl),
            altKey: Boolean(alt || modState.alt),
            shiftKey: Boolean(shift || modState.shift),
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
        // When canvas is focused (e.g. sketch dimension box), stagger slightly so if char 1
        // focuses eframe's hidden <input>, subsequent chars route through it cleanly.
        let i = 0;
        const step = function () {
            if (i >= chars.length) return;
            sendSingleChar(chars[i++]);
            if (i < chars.length) setTimeout(step, 18);
        };
        step();
    };

    window.__apkSyncState = function (ctrl, shift, alt, mode) {
        modState.ctrl = Boolean(ctrl);
        modState.shift = Boolean(shift);
        modState.alt = Boolean(alt);
        touchMode = mode || 'select';
    };

    // =========================================================================
    // 3) Touch Navigation Modes (Select / Orbit / Pan / Right-Click)
    //    Registered in window capture phase BEFORE SolidCraft WASM initializes.
    // =========================================================================
    window.__apkSetTouchMode = function (mode) {
        touchMode = mode || 'select';
    };

    let activeTouchPointerId = null;
    let activeTouchCount = 0;

    function isCanvasTarget(target) {
        return target && (target.id === 'solidcraft_canvas' || target.tagName === 'CANVAS');
    }

    function dispatchSyntheticMousePointer(canvas, type, src, button, buttons, forceShift) {
        const ev = new PointerEvent(type, {
            pointerId: 1,
            pointerType: 'mouse',
            isPrimary: true,
            button: button,
            buttons: buttons,
            clientX: src.clientX,
            clientY: src.clientY,
            screenX: src.screenX,
            screenY: src.screenY,
            ctrlKey: modState.ctrl,
            altKey: modState.alt,
            shiftKey: Boolean(forceShift || modState.shift),
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ev.__apkSynthetic = true;
        if (forceShift) ev.__apkForceShift = true;
        canvas.dispatchEvent(ev);
    }

    // Track multi-touch count so 2-finger pinch still passes through cleanly if user pinches
    window.addEventListener('touchstart', function (e) {
        activeTouchCount = e.touches.length;
        if (touchMode !== 'select' && isCanvasTarget(e.target) && e.touches.length === 1) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, { capture: true, passive: false });

    window.addEventListener('touchmove', function (e) {
        activeTouchCount = e.touches.length;
        if (touchMode !== 'select' && isCanvasTarget(e.target) && e.touches.length === 1) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, { capture: true, passive: false });

    window.addEventListener('touchend', function (e) {
        activeTouchCount = e.touches.length;
        if (touchMode !== 'select' && isCanvasTarget(e.target) && activeTouchPointerId !== null) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, { capture: true, passive: false });

    window.addEventListener('pointerdown', function (e) {
        if (e.__apkSynthetic || touchMode === 'select') return;
        if (e.pointerType !== 'touch' || !isCanvasTarget(e.target) || activeTouchCount > 1) return;

        e.preventDefault();
        e.stopImmediatePropagation();
        activeTouchPointerId = e.pointerId;
        const canvas = e.target;

        if (touchMode === 'orbit') {
            dispatchSyntheticMousePointer(canvas, 'pointerdown', e, 1, 4, false);
        } else if (touchMode === 'pan') {
            if (!modState.shift) dispatchKeyEvent('keydown', 'Shift', 'ShiftLeft', 16, false, false, true);
            dispatchSyntheticMousePointer(canvas, 'pointerdown', e, 1, 4, true);
        } else if (touchMode === 'right') {
            dispatchSyntheticMousePointer(canvas, 'pointerdown', e, 2, 2, false);
        }
    }, true);

    window.addEventListener('pointermove', function (e) {
        if (e.__apkSynthetic || activeTouchPointerId === null || e.pointerId !== activeTouchPointerId) return;
        e.preventDefault();
        e.stopImmediatePropagation();
        const canvas = document.getElementById('solidcraft_canvas') || e.target;

        if (touchMode === 'orbit') {
            dispatchSyntheticMousePointer(canvas, 'pointermove', e, -1, 4, false);
        } else if (touchMode === 'pan') {
            dispatchSyntheticMousePointer(canvas, 'pointermove', e, -1, 4, true);
        } else if (touchMode === 'right') {
            dispatchSyntheticMousePointer(canvas, 'pointermove', e, -1, 2, false);
        }
    }, true);

    function endSyntheticPointer(e) {
        if (e.__apkSynthetic || activeTouchPointerId === null || e.pointerId !== activeTouchPointerId) return;
        e.preventDefault();
        e.stopImmediatePropagation();
        activeTouchPointerId = null;
        const canvas = document.getElementById('solidcraft_canvas') || e.target;

        if (touchMode === 'orbit') {
            dispatchSyntheticMousePointer(canvas, 'pointerup', e, 1, 0, false);
        } else if (touchMode === 'pan') {
            dispatchSyntheticMousePointer(canvas, 'pointerup', e, 1, 0, true);
            if (!modState.shift) dispatchKeyEvent('keyup', 'Shift', 'ShiftLeft', 16, false, false, false);
        } else if (touchMode === 'right') {
            dispatchSyntheticMousePointer(canvas, 'pointerup', e, 2, 0, false);
            const ctxEv = new MouseEvent('contextmenu', {
                button: 2,
                buttons: 0,
                clientX: e.clientX,
                clientY: e.clientY,
                screenX: e.screenX,
                screenY: e.screenY,
                bubbles: true,
                cancelable: true
            });
            canvas.dispatchEvent(ctxEv);
            // Auto-return to normal select mode after one right-click
            touchMode = 'select';
            if (window.AndroidBridge && window.AndroidBridge.onTouchModeChanged) {
                window.AndroidBridge.onTouchModeChanged('select');
            }
        }
    }

    window.addEventListener('pointerup', endSyntheticPointer, true);
    window.addEventListener('pointercancel', endSyntheticPointer, true);

    // =========================================================================
    // 4) Blob / Data File Export Bridge to Android Storage Access Framework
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
