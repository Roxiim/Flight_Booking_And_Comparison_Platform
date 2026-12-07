import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App';
import './styles.css';
import './overrides.css';
import './index.css';
import './airline-admin-redesign.css';
import './visual-identity.css';
import './checkin.css';
import './system-status.css';

createRoot(document.getElementById('root')!).render(<React.StrictMode><App /></React.StrictMode>);
