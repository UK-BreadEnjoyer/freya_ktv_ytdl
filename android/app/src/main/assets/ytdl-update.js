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
  // The update controls live in Settings > Updates, not in the top bar.
  const css = document.createElement("style");
  css.textContent = "#checkUpdateBtn,#updateStatus,#updateAction{display:none!important}";
  document.head.appendChild(css);
  const keyBtn = document.createElement("button");
  keyBtn.className = "ghost big-action"; keyBtn.type = "button"; keyBtn.id = "settingsUpdateKeyBtn";
  keyBtn.textContent = "Update key";
  keyBtn.onclick = () => host()?.setUpdateKey?.();
  if(settingsBtn) settingsBtn.parentNode.insertBefore(keyBtn, settingsBtn.nextSibling);

  // Versions: the private app's own releases, installed through the native updater.
  const vbtn = $("versionsBtn"), vlist = $("versionList");
  if(vbtn && vlist){
    vbtn.onclick = () => {
      if(!vlist.classList.contains("hidden")){ vlist.classList.add("hidden"); return; }
      vlist.classList.remove("hidden");
      vlist.innerHTML = '<div class="version-row">Loading versions...</div>';
      host()?.listPrivateVersions?.();
    };
    window.__ktvVersions = function(r){
      if(!r.ok){
        vlist.innerHTML = "";
        const d = document.createElement("div"); d.className = "version-row";
        d.textContent = "Could not load versions: " + r.error; vlist.appendChild(d);
        return;
      }
      vlist.innerHTML = "";
      if(!r.versions.length){
        const d = document.createElement("div"); d.className = "version-row";
        d.textContent = "No versions found"; vlist.appendChild(d); return;
      }
      for(const v of r.versions){
        const b = document.createElement("button");
        b.className = "version-row"; b.type = "button";
        const t = document.createElement("span"); t.textContent = v.tag;
        const dt = document.createElement("span"); dt.className = "version-date"; dt.textContent = v.date;
        b.appendChild(t); b.appendChild(dt);
        if(v.current){
          const c = document.createElement("span"); c.className = "version-current"; c.textContent = "Current";
          b.appendChild(c);
        }
        b.onclick = () => {
          if(v.current){ toast("Already on " + v.tag); return; }
          if(!confirm("Install " + v.tag + "?\nAndroid may refuse an older version - if so, uninstall Freya KTV first (its data is lost).")) return;
          dismissed = false;
          status.textContent = "Downloading " + v.tag + "...";
          host().installPrivateVersion(v.asset);
        };
        vlist.appendChild(b);
      }
    };
  }
})();
