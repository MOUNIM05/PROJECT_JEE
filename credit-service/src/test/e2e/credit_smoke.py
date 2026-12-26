"""Run the credit workflow with real Eureka, Gateway, Customer-Service and file-backed H2."""

import argparse
import http.cookiejar
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request


ROOT = Path(__file__).resolve().parents[4]
SERVICES = ("discovery-service", "customer-service", "credit-service", "gateway-service")
JAVA_FLAGS = ("-Xms16m", "-Xmx128m", "-XX:ActiveProcessorCount=2", "-XX:+UseSerialGC",
              "-XX:TieredStopAtLevel=1", "-Xss384k", "-XX:ReservedCodeCacheSize=32m",
              "-XX:CompressedClassSpaceSize=48m", "-XX:MaxDirectMemorySize=48m", "-Dio.netty.eventLoopThreads=2")
PROCESS_FLAGS = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0


def available_ports(count):
    listeners = [socket.socket() for _ in range(count)]
    try:
        for listener in listeners:
            listener.bind(("127.0.0.1", 0))
        return [listener.getsockname()[1] for listener in listeners]
    finally:
        for listener in listeners:
            listener.close()


class Application:
    def __init__(self, directory, static_discovery):
        self.directory = directory
        self.static_discovery = static_discovery
        self.services = SERVICES[1:] if static_discovery else SERVICES
        self.ports = dict(zip(self.services, available_ports(len(self.services)), strict=True))
        self.java = str(Path(os.environ["JAVA_HOME"]) / "bin" / "java") if "JAVA_HOME" in os.environ else shutil.which("java")
        if not self.java:
            raise RuntimeError("Java 21 is required")
        self.environment = dict(os.environ, APP_DATA_DIR=str(directory / "data"), APP_KEYS_DIR=str(directory / "keys"),
                                DEMO_SEED="false", CUSTOMER_SERVICE_URL="", APP_SETUP_TOKEN="", SERVER_ADDRESS="127.0.0.1",
                                COOKIE_SECURE="false", SERVICE_IP="127.0.0.1", CREDIT_OIDC_ISSUER="")
        if not static_discovery:
            self.environment["EUREKA_URL"] = self.url("discovery-service", "/eureka/")
        self.processes = {}

    def url(self, name, path):
        return f"http://127.0.0.1:{self.ports[name]}{path}"

    def start(self, name):
        jar = ROOT / name / "target" / f"{name}-1.0.0-SNAPSHOT.jar"
        if not jar.is_file():
            raise RuntimeError(f"Build the executable JAR first: {jar}")
        discovery = ["--eureka.client.registry-fetch-interval-seconds=3"]
        if self.static_discovery:
            discovery = ["--eureka.client.enabled=false", *(
                f"--spring.cloud.discovery.client.simple.instances.{service}[0].uri={self.url(service, '')}"
                for service in ("customer-service", "credit-service")
            )]
        with (self.directory / f"{name}.log").open("a", encoding="utf-8") as log:
            self.processes[name] = subprocess.Popen(
                [self.java, *JAVA_FLAGS, f"-XX:ErrorFile={self.directory / 'hs_err_pid%p.log'}",
                 "-jar", str(jar), f"--server.port={self.ports[name]}",
                 "--spring.profiles.active=local", "--app.security.enabled=true",
                 "--springdoc.api-docs.enabled=false", "--springdoc.swagger-ui.enabled=false", *discovery,
                 "--server.tomcat.threads.min-spare=2", "--server.tomcat.threads.max=16",
                 "--spring.datasource.hikari.minimum-idle=1"],
                cwd=ROOT, env=self.environment, stdout=log, stderr=subprocess.STDOUT, creationflags=PROCESS_FLAGS)

        def ready():
            if self.processes[name].poll() is not None:
                raise RuntimeError(f"{name} exited; see {self.directory / (name + '.log')}")
            with urllib.request.urlopen(self.url(name, "/actuator/health"), timeout=3) as response:
                return json.load(response)["status"] == "UP"

        wait(ready, f"health {name}")
        print(f"UP {name}", flush=True)

    def stop(self, name):
        process = self.processes.pop(name, None)
        if process is not None and process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=20)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)

    def close(self):
        for name in reversed(list(self.processes)):
            self.stop(name)


def wait(check, label):
    limit = time.monotonic() + 120
    while time.monotonic() < limit:
        try:
            if check():
                return
        except (TimeoutError, urllib.error.URLError):
            pass
        time.sleep(1)
    raise RuntimeError(f"Timed out: {label}")


class Session:
    def __init__(self, base):
        self.base = base
        self.client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def send(self, method, path, status, payload=None):
        headers = {"Accept": "application/json"}
        body = None
        if method in {"POST", "PATCH"}:
            csrf = self.send("GET", "/auth/state", 200)
            headers[csrf["csrfHeader"]] = csrf["csrfToken"]
        if isinstance(payload, bytes):
            headers["Content-Type"] = "application/x-www-form-urlencoded"
            body = payload
        elif payload is not None:
            headers["Content-Type"] = "application/json"
            body = json.dumps(payload).encode()
        request = urllib.request.Request(self.base + path, data=body, headers=headers, method=method)
        try:
            response = self.client.open(request, timeout=15)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            data = response.read()
            if response.code != status:
                raise AssertionError(f"{method} {path}: expected {status}, got {response.code} {data[:350]!r}")
            return json.loads(data) if data else None

    def login(self, email, password):
        self.send("POST", "/auth/login", 200, urllib.parse.urlencode({"username": email, "password": password}).encode())


def registered(app, name):
    request = urllib.request.Request(app.url("discovery-service", "/eureka/apps"), headers={"Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=3) as response:
        applications = json.load(response)["applications"].get("application", [])
    return any(item["name"] == name.upper() and any(node["status"] == "UP" for node in item["instance"])
               for item in applications)


def run(app):
    subprocess.run([app.java, *JAVA_FLAGS, str(ROOT / "scripts" / "GenerateKeys.java"), app.environment["APP_KEYS_DIR"]],
                   cwd=ROOT, env=app.environment, check=True, timeout=60, creationflags=PROCESS_FLAGS)
    for name in app.services:
        app.start(name)
    if not app.static_discovery:
        for name in SERVICES[1:]:
            wait(lambda: registered(app, name), f"Eureka registration {name}")
        print("Eureka registered Customer-Service, Credit-Service and Gateway", flush=True)

    base = app.url("gateway-service", "")
    admin, client, other, advisor = (Session(base) for _ in range(4))
    password = secrets.token_urlsafe(28)
    admin.send("POST", "/auth/setup", 201, {"name": "Admin", "email": "admin@example.test", "password": password})
    admin.login("admin@example.test", password)
    for session, alias in ((client, "client"), (other, "other"), (advisor, "advisor")):
        email = f"{alias}@example.test"
        user = {"name": alias, "email": email, "password": password, "role": "CONSEILLER"}
        if session is not advisor:
            customer = admin.send("POST", "/customers", 201, {"name": alias, "email": email})
            user.update(role="CLIENT", customerId=customer["id"])
        admin.send("POST", "/auth/users", 201, user)
        session.login(email, password)

    body = {"amount": 1200.50, "durationMonths": 12}
    accepted = client.send("POST", "/credits", 201, body)
    rejected = client.send("POST", "/credits", 201, body)
    app.stop("customer-service")
    accepted_path = "/credits/" + accepted["reference"]
    rejected_path = "/credits/" + rejected["reference"]
    assert accepted["reference"] != rejected["reference"]
    assert accepted["channel"] == "ANGULAR"
    other.send("GET", accepted_path, 404)
    client.send("GET", "/credits/dashboard", 403)
    client.send("PATCH", accepted_path + "/accept", 403, {"reason": "No rights"})
    advisor.send("POST", "/credits", 403, body)
    assert len(advisor.send("GET", "/credits", 200)["content"]) == 2
    accepted_decision = advisor.send("PATCH", accepted_path + "/accept", 200, {"reason": "Dossier complet"})
    rejected_decision = advisor.send("PATCH", rejected_path + "/reject", 200, {"reason": "Dossier incomplet"})
    advisor.send("PATCH", accepted_path + "/reject", 409, {"reason": "Already decided"})
    metrics = advisor.send("GET", "/credits/dashboard", 200)
    assert accepted_decision["status"] == "ACCEPTEE" and rejected_decision["status"] == "REFUSEE"
    assert (metrics["pending"], metrics["accepted"], metrics["rejected"]) == (0, 1, 1)
    print("Gateway deposit, access isolation, decisions, duplicate protection and dashboard verified", flush=True)

    app.stop("credit-service")
    assert (app.directory / "data" / "credits.mv.db").is_file()
    app.start("credit-service")
    if not app.static_discovery:
        wait(lambda: registered(app, "credit-service"), "Eureka registration after restart")
    after = client.send("GET", accepted_path, 200)
    for key in ("reference", "status", "advisorId", "decisionReason"):
        assert after[key] == accepted_decision[key], key
    assert after["decidedAt"] and after["submittedAt"]
    assert client.send("GET", rejected_path, 200)["status"] == "REFUSEE"
    assert len(client.send("GET", "/credits/my-requests", 200)["content"]) == 2
    print("File-backed H2 retained both requests and their decisions after a process restart", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--static-discovery", action="store_true", help="Use in-process static discovery to save one JVM")
    options = parser.parse_args()
    runs = ROOT / ".run"
    runs.mkdir(exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix="credit-smoke-", dir=runs))
    app = Application(directory, options.static_discovery)
    try:
        run(app)
    finally:
        app.close()
        print(f"Isolated logs and databases: {directory}", flush=True)
