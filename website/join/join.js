// Hands the invitation to the app. It stays on this phone: browsers never send the part after "#" to
// a website, and this page sends nothing anywhere either.
{
  const APP = "io.github.rhlshlt.expensetracker";
  // Where the button leads if the app is not installed yet. The invitation is not passed on.
  const INSTALL = encodeURIComponent(`${location.origin}/install/`);
  const show = () => {
    const invite = location.hash.slice(1);
    const isComplete = /^[A-Za-z0-9._-]{40,200}$/.test(invite);
    document.getElementById("invited").hidden = !isComplete;
    document.getElementById("incomplete").hidden = isComplete;
    if (!isComplete) return;
    // Naming the app means that no other app can offer to open the invitation.
    document.getElementById("open").href = `intent://join/${invite}#Intent;scheme=expensetracker;package=${APP};S.browser_fallback_url=${INSTALL};end`;
    const isAndroid = /Android/i.test(navigator.userAgent);
    document.getElementById("open").hidden = !isAndroid;
    document.getElementById("other-device").hidden = isAndroid;
  };
  show();
  addEventListener("hashchange", show);
}
