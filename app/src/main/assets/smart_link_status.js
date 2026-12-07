function shivaShortLinkStatus(expectedUrl) {
    if (location.href !== expectedUrl) return null;
    const visible = element => {
        if (element.getClientRects().length === 0) return false;
        const style = getComputedStyle(element);
        return style.visibility === 'visible' && style.display !== 'none';
    };
    const challenge = [...document.querySelectorAll(
        '.g-recaptcha,.h-captcha,.cf-turnstile,iframe[title*="captcha" i],iframe[title*="challenge" i]'
    )].slice(0, 40).some(visible);
    const allowedLabels = ['continue', 'next', 'get link', 'proceed'];
    const action = [...document.querySelectorAll('button,a[href],input[type="submit"],[role="button"]')]
        .slice(0, 200)
        .filter(visible)
        .map(element => (element.getAttribute('aria-label') || element.innerText || element.value || '')
            .trim().toLowerCase().replace(/\s+/g, ' '))
        .find(label => allowedLabels.includes(label)) || '';
    let seconds = null;
    for (const element of [...document.querySelectorAll('[data-countdown],[role="timer"],#countdown,#timer')].slice(0, 16)) {
        if (!visible(element)) continue;
        const text = (element.innerText || '').trim();
        const match = /^(?:(\d{1,2}):([0-5]\d)|(\d{1,3})(?:\s*(?:s|sec|seconds))?)$/i.exec(text);
        if (!match) continue;
        const value = match[1] === undefined ? Number(match[3]) : Number(match[1]) * 60 + Number(match[2]);
        if (value <= 600) {
            seconds = value;
            break;
        }
    }
    return {challenge, action, seconds};
}
