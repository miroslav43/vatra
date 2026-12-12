/* „Intră cu contul copilului”: numele și parola puse de părinte. Parola trăiește doar în câmp, cât se scrie: nu se
   salvează, nu intră în vreun mesaj și nu ajunge în consolă. Erorile serverului se arată cum vin, în română. */

/** `back`: înapoi la cod; `done(view)`: conectat, mergem mai departe ca după un cod. */
function showLogin({ back, done }) {
  const name = el("input", {
    id: "login-name", type: "text", autocomplete: "off", autocapitalize: "none", spellcheck: "false",
    maxlength: "64", required: true,
  });
  const pass = el("input", {
    id: "login-pass", type: "password", autocomplete: "off", spellcheck: "false", maxlength: "128", required: true,
  });
  const reveal = el("input", {
    id: "login-show", type: "checkbox",
    onchange: () => { pass.type = reveal.checked ? "text" : "password"; },
  });
  const problem = el("p", { class: "error", role: "alert" });
  const submit = el("button", { type: "submit" }, "Intră");

  const enter = async (event) => {
    event.preventDefault();
    problem.textContent = "";
    submit.disabled = true;
    try {
      const view = await call("login", { username: name.value.trim(), password: pass.value, label: deviceLabel() });
      pass.value = "";
      done(view);
    } catch (error) {
      problem.textContent = error.message;
      submit.disabled = false;
      pass.focus();
    }
  };

  render(el("div", { class: "sheet" },
    el("h1", {}, "Intră cu contul tău"),
    el("p", {}, "Scrie numele și parola pe care ți le-a făcut un părinte în aplicația Vatra. "
      + "Dacă nu le știi, cere-i să ți le spună."),
    el("form", { onsubmit: enter },
      el("p", {}, el("label", { for: "login-name" }, "Numele tău de utilizator"), name),
      el("p", {}, el("label", { for: "login-pass" }, "Parola"), pass),
      el("p", {}, el("label", { for: "login-show", class: "check" }, reveal, " Arată parola")),
      el("p", { class: "soft small" }, "Părinții află că ai intrat pe un dispozitiv nou."),
      problem,
      el("div", { class: "actions" },
        submit,
        el("button", { type: "button", class: "quiet", onclick: back }, "Înapoi la cod")))));
  name.focus();
}
