(function () {
    // Rotation is an explicit user action. Keep the existing video element and
    // its playback; only fit a directly visible native-controls player.
    const key = '__shivaLandscapeVideoFit';
    if (typeof window[key] === 'function') window[key]();
    if (document.fullscreenElement || document.webkitFullscreenElement ||
        document.querySelector('input[type="password"],input[autocomplete="one-time-code"]')) return 'none';
    const active = [];
    for (const v of document.querySelectorAll('video')) {
        if (v.paused || v.ended || v.readyState < 2 || !v.videoWidth || !v.videoHeight) continue;
        const r = v.getBoundingClientRect(), s = getComputedStyle(v);
        if (s.visibility !== 'visible' || s.display === 'none' || Number(s.opacity) === 0) continue;
        const left = Math.max(0, r.left), top = Math.max(0, r.top);
        const right = Math.min(innerWidth, r.right), bottom = Math.min(innerHeight, r.bottom);
        const area = (right - left) * (bottom - top);
        if (right - left < 80 || bottom - top < 45 || area < 5000) continue;
        // Avoid promotional/inaccessible/covered elements. Do not remove any
        // overlay or access a cross-origin frame to find a player.
        if (v.closest('[data-ad-slot],[data-ad-client],.ad-showing,.preroll,.midroll,.advertisement')) continue;
        if (document.elementFromPoint((left + right) / 2, (top + bottom) / 2) !== v) continue;
        active.push({v, area});
    }
    active.sort((a,b) => b.area-a.area);
    if (!active.length) return 'none';
    const v = active[0].v;
    // For custom JS controls or protected playback keep the surrounding page
    // intact; the site still owns its fullscreen UI/permission.
    if (!v.controls || v.mediaKeys) return 'page';
    const values = {position:'fixed',top:'0px',left:'0px',right:'auto',bottom:'auto',
        width:'100vw',height:'100vh','min-width':'0px','min-height':'0px',
        'max-width':'none','max-height':'none','margin-top':'0px','margin-right':'0px',
        'margin-bottom':'0px','margin-left':'0px','box-sizing':'border-box',
        'object-fit':'contain','background-color':'black'};
    const changes = [];
    for (const [name,value] of Object.entries(values)) {
        const old = v.style.getPropertyValue(name), priority = v.style.getPropertyPriority(name);
        v.style.setProperty(name,value,'important');
        changes.push([name,old,priority,v.style.getPropertyValue(name)]);
    }
    // Restore only the properties we still own; preserve changes made later by
    // the site. No z-index changes, no moving or recreating a media element.
    const restore = () => {
        for (const [name,old,priority,applied] of changes) {
            if (v.style.getPropertyValue(name) !== applied || v.style.getPropertyPriority(name) !== 'important') continue;
            if (old) v.style.setProperty(name,old,priority); else v.style.removeProperty(name);
        }
        if (window[key] === restore) delete window[key];
    };
    window[key] = restore;
    const fitted = v.getBoundingClientRect();
    // Transformed/clipped containers may prevent fixed positioning. Fall back
    // to the normal player page rather than rewriting the site's structure.
    if (Math.abs(fitted.left)>2 || Math.abs(fitted.top)>2 ||
        fitted.width<innerWidth-2 || fitted.height<innerHeight-2) {
        restore(); return 'page';
    }
    return 'video';
})()
