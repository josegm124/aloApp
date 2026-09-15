import { useState } from "react";
import { LoginForm } from "./components/LoginForm";
import { RegisterForm } from "./components/RegisterForm";
import { Dashboard } from "./components/Dashboard";
import { useAuth } from "./auth/useAuth";
import "./App.css";

type Screen = "login" | "register";

export function App() {
  const auth = useAuth();
  const [screen, setScreen] = useState<Screen>("login");

  if (auth.tokens) {
    return (
      <main className="app">
        <Dashboard auth={auth} />
      </main>
    );
  }

  return (
    <main className="app">
      {screen === "login" ? (
        <LoginForm auth={auth} onSwitchToRegister={() => setScreen("register")} />
      ) : (
        <RegisterForm auth={auth} onSwitchToLogin={() => setScreen("login")} />
      )}
    </main>
  );
}
