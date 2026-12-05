import { useEffect, useState, type FormEvent } from 'react';
import { api, type User } from './api';

/** T-D2: the signed-in user's own profile (customers and platform admins) (GET/PUT /users/me); a saved change returns a fresh token. */
export default function ProfilePage({onSaved}:{onSaved:(token:string,user:User)=>void}){
  const [profile,setProfile]=useState<User|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState(''),[saving,setSaving]=useState(false);
  useEffect(()=>{api<User>('/users/me').then(setProfile).catch(e=>setError((e as Error).message));},[]);
  async function save(e:FormEvent<HTMLFormElement>){
    e.preventDefault();const form=e.currentTarget;const f=new FormData(form);
    const text=(name:string)=>String(f.get(name)||'').trim();
    const body={firstName:text('firstName'),lastName:text('lastName'),email:text('email'),phoneNumber:text('phoneNumber')||null,currentPassword:text('currentPassword')||null,newPassword:text('newPassword')||null};
    setSaving(true);setError('');setNotice('');
    try{const r=await api<{accessToken:string;user:User}>('/users/me',{method:'PUT',body:JSON.stringify(body)});onSaved(r.accessToken,r.user);setProfile(r.user);setNotice('Profile saved.');
      (form.elements.namedItem('currentPassword') as HTMLInputElement).value='';(form.elements.namedItem('newPassword') as HTMLInputElement).value='';}
    catch(err){setError((err as Error).message);}finally{setSaving(false);}
  }
  return <main className="page-wrap profile-page"><div className="eyebrow">YOUR ACCOUNT</div><div className="page-title-row"><div><h1>Your <em>profile.</em></h1><p>Keep your contact details up to date.</p></div></div>
    {error&&<div className="notice error">{error}</div>}{notice&&<div className="notice success" role="status">{notice}</div>}
    {profile?<form className="profile-form" onSubmit={save} key={profile.email}>
      <label>First name<input name="firstName" defaultValue={profile.firstName} required maxLength={100} autoComplete="given-name"/></label>
      <label>Last name<input name="lastName" defaultValue={profile.lastName} required maxLength={100} autoComplete="family-name"/></label>
      <label>Email<input name="email" type="email" defaultValue={profile.email} required maxLength={150} autoComplete="email"/></label>
      <label>Phone<input name="phoneNumber" type="tel" defaultValue={profile.phoneNumber||''} maxLength={20} placeholder="+40 721 234 567" pattern="[+0-9 ()-]{8,20}" autoComplete="tel"/></label>
      <fieldset><legend>Security</legend><p className="fine-print">Your current password is needed only to change your email or password.</p>
        <label>Current password<input name="currentPassword" type="password" maxLength={128} autoComplete="current-password"/></label>
        <label>New password<input name="newPassword" type="password" minLength={12} maxLength={128} autoComplete="new-password"/></label></fieldset>
      <button className="primary-button" disabled={saving}>{saving?'Saving…':'Save profile'}</button></form>:!error&&<p className="fine-print">Loading your profile…</p>}
  </main>;
}
