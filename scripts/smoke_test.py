"""Tests HTTP sur les six vrais services locaux, sans package Python tiers.

Lancer apres Start-Project.ps1. --resilience arrete et relance uniquement
le customer-service suivi dans .run par les scripts du projet.
"""
import argparse
import json
import subprocess
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}))
PASSED = []


def request(port, path, method="GET", payload=None, expected=200):
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=data, method=method,
                                 headers={"Accept": "application/json", "Content-Type": "application/json"})
    try:
        with HTTP.open(req, timeout=30) as response:
            status, body = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, body = error.code, error.read()
    assert status == expected, f"{method} {port}{path}: HTTP {status}, attendu {expected}: {body[:300]!r}"
    return json.loads(body) if body else None


def check(name, condition):
    assert condition, name
    PASSED.append(name)
    print(f"OK - {name}", flush=True)


def wait_for_registry():
    required = {"CUSTOMER-SERVICE", "EBANK-SERVICE", "MCP-SERVER", "AI-AGENT-SERVICE", "GATEWAY-SERVICE"}
    for _ in range(90):
        registry = request(8761, "/eureka/apps")
        applications = registry["applications"].get("application", [])
        if isinstance(applications, dict):
            applications = [applications]
        available = {app["name"] for app in applications}
        if required <= available:
            check("cinq services enregistres dans Eureka", True)
            return
        time.sleep(1)
    raise AssertionError("Services manquants dans Eureka")


def powershell(script, *arguments):
    subprocess.run(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                    str(ROOT / "scripts" / script), *arguments], cwd=ROOT, check=True)


def run(resilience=False):
    wait_for_registry()
    # Chaque route peut attendre son propre rafraichissement Eureka/LoadBalancer.
    for attempt in range(90):
        try:
            customers = request(8888, "/customers")
            request(8888, "/accounts")
            # 405 confirme que l'agent est joignable, sans appeler le modele ni MCP.
            request(8888, "/chat", expected=405)
            break
        except (AssertionError, urllib.error.URLError):
            if attempt == 89:
                raise
            time.sleep(1)
    check("donnees clients fictives via Gateway", any(c["email"] == "alice@example.test" for c in customers))
    customer = request(8888, "/customers", "POST", {"name": "Smoke Demo", "email": f"smoke-{uuid.uuid4()}@example.test"}, 201)
    customer_id = customer["id"]
    account = request(8888, "/accounts", "POST", {"type": "CURRENT", "customerId": customer_id}, 201)
    account_id = account["id"]
    check("creation de compte avec validation OpenFeign", account["balance"] == 0)
    request(8888, f"/accounts/{account_id}", "PUT", {"type": "SAVING"})
    request(8888, f"/accounts/{account_id}/credit", "POST", {"amount": 150})
    request(8888, f"/accounts/{account_id}/debit", "POST", {"amount": 26.55})
    balance = request(8888, f"/accounts/{account_id}/balance")
    check("credit, debit et solde exact", balance["balance"] == 123.45 and balance["simulated"])
    request(8888, f"/accounts/{account_id}/debit", "POST", {"amount": 1000}, 409)
    request(8888, f"/accounts/{account_id}/credit", "POST", {"amount": -1}, 400)
    history = request(8888, f"/accounts/{account_id}/operations")
    check("rejets sans modification de l'historique", len(history) == 2)
    owner = request(8888, f"/accounts/{account_id}/owner")
    check("proprietaire obtenu par OpenFeign et Eureka", owner["status"] == "AVAILABLE" and owner["customer"]["id"] == customer_id)
    cases = [
        ({"message": "Affiche la liste des clients", "language": "fr"}, "getAllCustomers", "Smoke Demo"),
        ({"message": f"Affiche le client {customer_id}", "language": "fr"}, "getCustomerById", "Smoke Demo"),
        ({"message": f"Quels sont les comptes du client {customer_id} ?", "language": "fr"}, "getCustomerAccounts", account_id),
        ({"message": "What is the balance?", "language": "en", "accountId": account_id}, "getAccountBalance", "123.45"),
        ({"message": "Affiche les dernieres operations", "accountId": account_id}, "getAccountOperations", "DEBIT"),
    ]
    for message, tool, expected in cases:
        response = request(8888, "/chat", "POST", message)
        check("agent -> MCP -> " + tool, response["mode"] == "demo" and response["tool"] == tool and expected in response["answer"])
    response = request(8888, "/chat", "POST", {"message": "Quel est le solde de ce compte ?"})
    check("contexte manquant demande sans inventer", response["tool"] is None and "identifiant" in response["answer"])
    if resilience:
        powershell("Stop-Project.ps1", "-Service", "customer-service")
        try:
            for _ in range(6):
                fallback = request(8082, f"/accounts/{account_id}/owner")
                assert fallback["status"] == "UNAVAILABLE" and fallback["customer"] is None
            states = request(8082, "/actuator/circuitbreakers")
            check("arret Customer-Service : circuit OPEN et fallback explicite", "OPEN" in json.dumps(states))
            check("solde bancaire disponible pendant la panne", request(8082, f"/accounts/{account_id}/balance")["balance"] == 123.45)
            reply = request(8888, "/chat", "POST", {"message": "Affiche la liste des clients"})
            check("agent signale l'indisponibilite du service", "indisponibles" in reply["answer"])
        finally:
            powershell("Start-Project.ps1", "-Service", "customer-service")
        for _ in range(40):
            result = request(8082, "/accounts/DEMO-CURRENT-1/owner")
            if result["status"] == "AVAILABLE":
                break
            time.sleep(1)
        check("reprise des appels apres redemarrage", result["status"] == "AVAILABLE")
        # Deux succes en HALF_OPEN sont necessaires pour fermer le circuit.
        request(8082, "/accounts/DEMO-CURRENT-1/owner")
        check("circuit referme apres deux succes", "CLOSED" in json.dumps(request(8082, "/actuator/circuitbreakers")))
    request(8888, f"/accounts/{account_id}/debit", "POST", {"amount": 123.45})
    request(8888, f"/accounts/{account_id}", "DELETE", expected=204)
    # H2 perd les clients temporaires lorsque Customer-Service redemarre.
    if not resilience:
        request(8888, f"/customers/{customer_id}", "DELETE", expected=204)
    check("nettoyage du compte de test", True)
    report = {"passed": len(PASSED), "checks": PASSED, "resilience": resilience,
              "time": time.strftime("%Y-%m-%dT%H:%M:%S%z")}
    (ROOT / ".run" / "smoke-results.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"{len(PASSED)} verifications HTTP reussies.", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--resilience", action="store_true")
    run(parser.parse_args().resilience)
