/* Private copy: replaces the original's updater. Kept in its own file so the
   original's changes to index.html keep merging cleanly. */
(function(){
  const host = () => window.KtvHost;
  const btn = $("checkUpdateBtn"), status = $("updateStatus"), act = $("updateAction");
  const banner = $("updateBanner"), bannerText = $("updateBannerText"), install = $("updateBannerBtn");
  let dismissed = false;

  window.checkForUpdates = function(auto){ host()?.checkPrivateUpdate?.(!auto); };

  function button(label, onclick){
    const b = document.createElement("button");
    b.className = "btn"; b.type = "button"; b.textContent = label; b.onclick = onclick;
    act.appendChild(b);
  }
  // 1.52 moved updates into a Settings tab: mirror the status and buttons there.
  const settingsStatus = $("settingsUpdateStatus");
  let settingsAct = null;
  if(settingsStatus){
    settingsAct = document.createElement("span");
    settingsAct.id = "settingsUpdateAction";
    settingsStatus.parentNode.appendChild(settingsAct);
  }
  const settingsBtn = $("settingsCheckUpdateBtn");
  if(settingsBtn) settingsBtn.onclick = () => { dismissed = false; window.checkForUpdates(false); };
  const mirror = () => {
    if(settingsStatus) settingsStatus.textContent = status.textContent;
    if(settingsAct){
      settingsAct.innerHTML = "";
      for(const b of act.querySelectorAll("button")){
        const c = document.createElement("button");
        c.className = b.className; c.type = "button"; c.textContent = b.textContent; c.onclick = b.onclick;
        settingsAct.appendChild(c);
      }
    }
  };
  window.__ktvUpdate = function(u){
    act.innerHTML = "";
    status.textContent = u.message;
    setTimeout(mirror, 0);
    if(u.state === "nokey") button("Add update key", () => host().setUpdateKey());
    if(u.state === "available") button("Merge and build", () => { dismissed = false; host().checkPrivateUpdate(true); });
    if(u.state === "conflict") button("Open GitHub to merge", () => host().openPrivateMerge());
    if(u.state === "error") button("Change update key", () => host().setUpdateKey());
    if(u.state === "ready"){
      button("Install", () => host().installPrivateUpdate());
      bannerText.textContent = u.message;
      if(!dismissed) banner.classList.add("show");
    } else banner.classList.remove("show");
  };

  btn.onclick = () => { dismissed = false; window.checkForUpdates(false); };
  install.textContent = "Install";
  install.onclick = () => host()?.installPrivateUpdate?.();
  $("updateLaterBtn").onclick = () => { dismissed = true; banner.classList.remove("show"); };
  if(host()?.checkPrivateUpdate){
    // The original hides its own button once the page has started.
    const css = document.createElement("style");
    css.textContent = "#checkUpdateBtn{display:inline-block!important}";
    document.head.appendChild(css);
  } else btn.style.display = "none";
})();
