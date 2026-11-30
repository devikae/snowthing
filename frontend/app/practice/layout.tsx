import { Footer, TopNav } from "../components/SiteChrome";
import "../tools/tools.css";
import "./practice.css";

export default function PracticeLayout({ children }: { children: React.ReactNode }) {
  return <div className="community-page"><TopNav /><main className="community-container rider-tools practice">{children}</main><Footer /></div>;
}
