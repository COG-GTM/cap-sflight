import cds from '@sap/cds'
const { GET, expect } = cds.test(__dirname+'/..')

const statusOf = (url: string, auth?: { username: string, password?: string }) =>
  GET(url, { auth }).then(res => res.status, err => err.response?.status ?? err.status)

describe('AnalyticsService authorization', () => {

  for (const entity of ['Travels', 'Bookings', 'BookingStatus']) {
    it(`rejects anonymous GET /analytics/${entity}`, async () => {
      expect(await statusOf(`/analytics/${entity}`)).to.equal(401)
    })
  }

  it('rejects anonymous GET /analytics/$metadata', async () => {
    expect(await statusOf('/analytics/$metadata')).to.equal(401)
  })

  it('serves Travels to an authenticated user without roles', async () => {
    const { status, data } = await GET('/analytics/Travels?$top=1', { auth: { username: 'rose', password: '' } })
    expect(status).to.equal(200)
    expect(data.value).to.have.length(1)
  })

  for (const path of ['Bookings?$top=1', 'BookingStatus', '$metadata']) {
    it(`serves /analytics/${path} to an authenticated user without roles`, async () => {
      const { status } = await GET(`/analytics/${path}`, { auth: { username: 'rose', password: '' } })
      expect(status).to.equal(200)
    })
  }
})
