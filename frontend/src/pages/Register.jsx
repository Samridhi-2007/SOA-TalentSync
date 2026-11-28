import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { candidateRegister, resendEmailOtp, verifyEmailOtp } from '../services/api'
import '../../src/App.css'

function storeUser(response, form) {
  if (response?.token) {
    localStorage.setItem('token', response.token)
  }

  localStorage.setItem('userEmail', response?.email || form.email)
  if (response?.role) localStorage.setItem('userRole', response.role)

  if (response?.name || form.name) {
    localStorage.setItem('userName', response?.name || form.name)
  }
}

export default function Register() {
  const navigate = useNavigate()
  const [form, setForm] = useState({ name: '', email: '', password: '', role: 'JOB_SEEKER' })
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [success, setSuccess] = useState('')
  const [verificationStep, setVerificationStep] = useState(false)
  const [otp, setOtp] = useState('')
  const [resendLoading, setResendLoading] = useState(false)

  const updateField = (event) => {
    setForm({ ...form, [event.target.name]: event.target.value })
  }

  const handleSubmit = async (event) => {
    event.preventDefault()
    setLoading(true)
    setError('')
    setSuccess('')

    try {
      const response = await candidateRegister(form)
      setVerificationStep(true)
      setSuccess(response?.message || 'Verification code sent. Enter it to finish registration.')
    } catch (requestError) {
      setError(requestError.message || 'Unable to create your account. Please try again.')
    } finally {
      setLoading(false)
    }
  }

  const handleVerify = async (event) => {
    event.preventDefault()
    setLoading(true)
    setError('')
    setSuccess('')
    try {
      const response = await verifyEmailOtp({ email: form.email, otp })
      storeUser(response, form)
      setSuccess('Email verified. Redirecting...')
      navigate('/candidate/dashboard')
    } catch (requestError) {
      setError(requestError.message || 'Unable to verify this code. Please try again.')
    } finally {
      setLoading(false)
    }
  }

  const handleResend = async () => {
    setResendLoading(true)
    setError('')
    setSuccess('')
    try {
      const response = await resendEmailOtp(form.email)
      setSuccess(response?.message || 'A new code was requested.')
    } catch (requestError) {
      setError(requestError.message || 'Unable to resend the code yet.')
    } finally {
      setResendLoading(false)
    }
  }

  return (
    <main className="auth" style={{ minHeight: 'calc(100vh - 76px)', display: 'grid', placeItems: 'center', padding: '60px 9%' }}>
      <section style={{ width: '100%', maxWidth: '460px', background: '#ffffff', border: '1px solid #dce4d7', borderRadius: '18px', padding: '36px', boxShadow: '0 16px 45px #bac8b544' }}>
        <p className="eyebrow">JOIN TALENTSYNC</p>
        <h1 style={{ marginTop: 0 }}>{verificationStep ? 'Verify your email' : 'Create your account'}</h1>
        <p style={{ color: '#637169', lineHeight: 1.6 }}>{verificationStep ? `Enter the six-digit code sent to ${form.email}.` : 'Build your candidate profile and find opportunities that fit your goals.'}</p>

        {!verificationStep ? <form onSubmit={handleSubmit} style={{ display: 'grid', gap: '16px', marginTop: '28px' }}>
          <label>
            Name
            <input name="name" type="text" value={form.name} onChange={updateField} required autoComplete="name" style={{ display: 'block', width: '100%', marginTop: '7px', padding: '12px', border: '1px solid #cbd8ca', borderRadius: '8px' }} />
          </label>
          <label>
            Email
            <input name="email" type="email" value={form.email} onChange={updateField} required autoComplete="email" style={{ display: 'block', width: '100%', marginTop: '7px', padding: '12px', border: '1px solid #cbd8ca', borderRadius: '8px' }} />
          </label>
          <label>
            Password
            <input name="password" type="password" value={form.password} onChange={updateField} required autoComplete="new-password" style={{ display: 'block', width: '100%', marginTop: '7px', padding: '12px', border: '1px solid #cbd8ca', borderRadius: '8px' }} />
          </label>
          <label>
            Role
            <input name="role" value={form.role} readOnly style={{ display: 'block', width: '100%', marginTop: '7px', padding: '12px', border: '1px solid #cbd8ca', borderRadius: '8px', background: '#f2f5ed' }} />
          </label>

          {error && <p role="alert" style={{ color: '#a33a32', margin: 0 }}>{error}</p>}
          {success && <p role="status" style={{ color: '#587915', margin: 0 }}>{success}</p>}

          <button type="submit" disabled={loading} style={{ marginTop: '8px', opacity: loading ? 0.7 : 1 }}>
            {loading ? 'Creating account...' : 'Create account'}
          </button>
        </form> : <form onSubmit={handleVerify} style={{ display: 'grid', gap: '16px', marginTop: '28px' }}>
          <label>
            Six-digit verification code
            <input name="otp" type="text" inputMode="numeric" pattern="[0-9]{6}" maxLength={6} value={otp} onChange={(event) => setOtp(event.target.value.replace(/\D/g, '').slice(0, 6))} required autoComplete="one-time-code" style={{ display: 'block', width: '100%', marginTop: '7px', padding: '12px', border: '1px solid #cbd8ca', borderRadius: '8px' }} />
          </label>
          {error && <p role="alert" style={{ color: '#a33a32', margin: 0 }}>{error}</p>}
          {success && <p role="status" style={{ color: '#587915', margin: 0 }}>{success}</p>}
          <button type="submit" disabled={loading} style={{ marginTop: '8px', opacity: loading ? 0.7 : 1 }}>
            {loading ? 'Verifying...' : 'Verify email'}
          </button>
          <button type="button" onClick={handleResend} disabled={resendLoading} style={{ opacity: resendLoading ? 0.7 : 1 }}>
            {resendLoading ? 'Sending...' : 'Resend code'}
          </button>
        </form>}

        {!verificationStep && error && <p role="alert" style={{ color: '#a33a32', marginTop: '14px' }}>{error}</p>}
        {!verificationStep && success && <p role="status" style={{ color: '#587915', marginTop: '14px' }}>{success}</p>}

        {!verificationStep && <p style={{ color: '#637169', marginBottom: 0, marginTop: '24px' }}>
          Already have an account? <Link to="/login" style={{ color: '#6d8e16', fontWeight: 700 }}>Sign in</Link>
        </p>}
      </section>
    </main>
  )
}
