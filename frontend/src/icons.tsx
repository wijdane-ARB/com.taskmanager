import type {ReactNode} from 'react';
const paths:Record<string,ReactNode>={
 box:<><path d="m12 3 9 5v8l-9 5-9-5V8l9-5Z"/><path d="m3 8 9 5 9-5M12 13v8M7.5 5.5l9 5"/></>,
 folder:<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/>,
 projects:<><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/><path d="M8 11v5m4-5v3m4-3v6"/></>,
 chevron:<path d="m9 18 6-6-6-6"/>, down:<path d="m6 9 6 6 6-6"/>, switch:<path d="m8 9 4-4 4 4m-8 6 4 4 4-4"/>,
 plus:<path d="M12 5v14M5 12h14"/>, close:<path d="m6 6 12 12M18 6 6 18"/>,
 message:<path d="M21 11.5a8.5 8.5 0 0 1-8.5 8.5H4l2-5A8.5 8.5 0 1 1 21 11.5Z"/>,
 chart:<><path d="M3 3v18h18M8 16v-4m5 4V8m5 8V5"/></>,
 list:<><path d="M8 6h13M8 12h13M8 18h13"/><path d="M3 6h.01M3 12h.01M3 18h.01" strokeWidth="3"/></>,
 check:<><path d="m3 6 2 2 3-4M3 13l2 2 3-4M10 6h11M10 13h11M10 20h11"/></>,
 users:<><circle cx="9" cy="8" r="3"/><path d="M3 20v-2a6 6 0 0 1 12 0v2m2-15a3 3 0 0 1 0 6m1 3a5 5 0 0 1 3 4v2"/></>,
 search:<><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 5 5"/></>,
 sun:<><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l2 2m10 10 2 2M5 19l2-2M17 7l2-2"/></>,
 moon:<path d="M20.9 14.1A9 9 0 1 1 10 3.1 7 7 0 0 0 20.9 14.1Z"/>,
 board:<><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M9 4v16m6-16v16"/></>,
 calendar:<><rect x="3" y="5" width="18" height="16" rx="2"/><path d="M16 3v4M8 3v4M3 10h18m-13 5h2m4 0h2"/></>,
 filter:<><path d="M3 6h18M3 12h18M3 18h18"/><path d="M8 4v4m8 2v4m-6 2v4" strokeWidth="3"/></>,
 grip:<><path d="M9 5h.01M15 5h.01M9 12h.01M15 12h.01M9 19h.01M15 19h.01" strokeWidth="3"/></>,
 logout:<><path d="M10 4H5a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h5m4-12 4 4-4 4m-6-4h13"/></>,
 refresh:<><path d="M20 11a8 8 0 0 0-14-5L3 9m0-5v5h5m-4 4a8 8 0 0 0 14 5l3-3m0 5v-5h-5"/></>,
 repeat:<><path d="m17 2 4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4m14-1v2a3 3 0 0 1-3 3H3"/></>
};
export function Icon({name,className}:{name:string;className?:string}){return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]??paths.box}</svg>}
