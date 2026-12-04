(function () {
  var toggle = document.querySelector(".nav-toggle");
  var nav = document.getElementById("site-nav");
  if (toggle && nav) {
    toggle.addEventListener("click", function () {
      var open = nav.classList.toggle("open");
      toggle.setAttribute("aria-expanded", open ? "true" : "false");
    });
    nav.addEventListener("click", function (e) {
      if (e.target.tagName === "A") {
        nav.classList.remove("open");
        toggle.setAttribute("aria-expanded", "false");
      }
    });
  }

  var filters = document.querySelectorAll(".filters button");
  var shots = document.querySelectorAll(".shot");
  var appGallery = document.getElementById("gallery-app");
  var pdfBlock = document.getElementById("gallery-pdf-block");
  filters.forEach(function (btn) {
    btn.addEventListener("click", function () {
      filters.forEach(function (b) { b.setAttribute("aria-pressed", "false"); });
      btn.setAttribute("aria-pressed", "true");
      var group = btn.getAttribute("data-filter");
      appGallery.hidden = group === "pdf";
      pdfBlock.hidden = group === "app" || group === "more";
      shots.forEach(function (s) {
        s.hidden = group !== "all" && s.getAttribute("data-group") !== group;
      });
    });
  });

  var lb = document.querySelector(".lightbox");
  if (!lb) return;
  var lbImg = lb.querySelector("img");
  var lbCap = lb.querySelector(".lb-cap");
  var current = -1;
  var lastFocus = null;
  var visible = function () { return Array.prototype.filter.call(shots, function (s) { return !s.hidden && !s.closest("[hidden]"); }); };

  function openAt(list, i) {
    current = i;
    lastFocus = document.activeElement;
    var img = list[i].querySelector("img");
    lbImg.src = img.getAttribute("data-full") || img.src;
    lbImg.alt = img.alt;
    lbCap.textContent = list[i].querySelector("figcaption").textContent;
    lb.classList.add("open");
    document.body.classList.add("lb-open");
    lb.querySelector(".lb-close").focus();
  }
  function close() {
    lb.classList.remove("open");
    document.body.classList.remove("lb-open");
    lbImg.removeAttribute("src");
    if (lastFocus) lastFocus.focus();
  }
  function step(d) {
    var list = visible();
    if (!list.length) return;
    openAt(list, (current + d + list.length) % list.length);
  }

  shots.forEach(function (s) {
    s.querySelector("button").addEventListener("click", function () {
      var list = visible();
      openAt(list, list.indexOf(s));
    });
  });
  lb.querySelector(".lb-close").addEventListener("click", close);
  lb.querySelector(".lb-prev").addEventListener("click", function () { step(-1); });
  lb.querySelector(".lb-next").addEventListener("click", function () { step(1); });
  lb.addEventListener("click", function (e) { if (e.target === lb) close(); });
  document.addEventListener("keydown", function (e) {
    if (!lb.classList.contains("open")) return;
    if (e.key === "Escape") close();
    else if (e.key === "ArrowRight") step(1);
    else if (e.key === "ArrowLeft") step(-1);
    else if (e.key === "Tab") {
      var f = lb.querySelectorAll("button");
      var first = f[0], last = f[f.length - 1];
      if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
      else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
    }
  });
})();
