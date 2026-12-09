import cds from '@sap/cds'
const { GET, POST, PATCH, DELETE, axios, expect } = cds.test(__dirname+'/..')
axios.defaults.headers['content-type'] = 'application/json;IEEE754Compatible=true'
axios.defaults.validateStatus = () => true

const reviewer = { auth: { username: 'martha', password: '' } } // reviewer role
const noRole = { auth: { username: 'rose', password: '' } } // authenticated, no role
const admin = { auth: { username: 'admin', password: 'admin' } }

const travel = (uuid: string) => `/processor/Travel(TravelUUID='${uuid}',IsActiveEntity=true)`
const OPEN_BUSINESS_TRIP = '52657221A8E4645C17002DF03754AB66' // TravelID 1, Open
const OPEN_VACATION_1 = '53657221A8E4645C17002DF03754AB66'    // TravelID 2, Open
const OPEN_VACATION_2 = '54657221A8E4645C17002DF03754AB66'    // TravelID 3, Open
const OPEN_VACATION_3 = '55657221A8E4645C17002DF03754AB66'    // TravelID 4, Open
const OPEN_DRAFT_TRAVEL = '5D657221A8E4645C17002DF03754AB66' // TravelID 12, Open
const CANCELED_TRAVEL = '56657221A8E4645C17002DF03754AB66'    // TravelID 5, Canceled
const ACCEPTED_TRAVEL = '59657221A8E4645C17002DF03754AB66'    // TravelID 8, Accepted
const CANCELED_TRAVEL_2 = '5B657221A8E4645C17002DF03754AB66'  // TravelID 10, Canceled
const ACCEPTED_TRAVEL_2 = '5C657221A8E4645C17002DF03754AB66'  // TravelID 11, Accepted

const statusOf = async (uuid: string) => (await GET (travel(uuid), admin)).data.TravelStatus_code

describe ('AnalyticsService: BookingStatus value help is read-only', () => {

  it ('lets any signed-in user read BookingStatus', async () => {
    const { status, data } = await GET (`/analytics/BookingStatus`, noRole)
    expect (status) .to.equal (200)
    expect (data.value.map(s => s.code)) .to.include.members (['N','B','X'])
  })

  it ('rejects PATCH on BookingStatus from a user without role', async () => {
    const { status } = await PATCH (`/analytics/BookingStatus('B')`, { name: 'Waitlisted' }, noRole)
    expect (status) .to.be.oneOf ([403, 405])
  })

  it ('rejects PATCH, POST and DELETE on BookingStatus even for admin', async () => {
    expect ((await PATCH (`/analytics/BookingStatus('B')`, { name: 'Waitlisted' }, admin)).status) .to.be.oneOf ([403, 405])
    expect ((await POST (`/analytics/BookingStatus`, { code: 'W', name: 'Waitlisted' }, admin)).status) .to.be.oneOf ([403, 405])
    expect ((await DELETE (`/analytics/BookingStatus('X')`, admin)).status) .to.be.oneOf ([403, 405])
  })

  it ('keeps the BookingStatus names unchanged', async () => {
    const { data } = await GET (`/analytics/BookingStatus('B')`, admin)
    expect (data.name) .to.equal ('Booked')
  })
})

describe ('TravelService: accept/reject only from Open', () => {

  it ('lets a reviewer accept an Open travel', async () => {
    const { status } = await POST (`${travel(OPEN_BUSINESS_TRIP)}/TravelService.acceptTravel`, {}, reviewer)
    expect (status) .to.equal (204)
    expect (await statusOf(OPEN_BUSINESS_TRIP)) .to.equal ('A')
  })

  it ('lets a reviewer reject an Open travel', async () => {
    const { status } = await POST (`${travel(OPEN_VACATION_1)}/TravelService.rejectTravel`, {}, reviewer)
    expect (status) .to.equal (204)
    expect (await statusOf(OPEN_VACATION_1)) .to.equal ('X')
  })

  it ('rejects accepting a Canceled travel with 409', async () => {
    const { status } = await POST (`${travel(CANCELED_TRAVEL)}/TravelService.acceptTravel`, {}, reviewer)
    expect (status) .to.equal (409)
    expect (await statusOf(CANCELED_TRAVEL)) .to.equal ('X')
  })

  it ('rejects rejecting an Accepted travel with 409', async () => {
    const { status } = await POST (`${travel(ACCEPTED_TRAVEL)}/TravelService.rejectTravel`, {}, reviewer)
    expect (status) .to.equal (409)
    expect (await statusOf(ACCEPTED_TRAVEL)) .to.equal ('A')
  })

  it ('rejects accepting an already Accepted travel with 409', async () => {
    const { status } = await POST (`${travel(ACCEPTED_TRAVEL)}/TravelService.acceptTravel`, {}, reviewer)
    expect (status) .to.equal (409)
  })
})

describe ('TravelService: deductDiscount only on Open travels and only once', () => {

  it ('deducts the discount once from an Open travel', async () => {
    const { data: before } = await GET (travel(OPEN_VACATION_2), admin)
    const { status, data } = await POST (`${travel(OPEN_VACATION_2)}/TravelService.deductDiscount`, { percent: 10 }, reviewer)
    expect (status) .to.equal (200)
    expect (Number(data.BookingFee)) .to.equal (Number(before.BookingFee) * 0.9)
    expect (data.DiscountApplied) .to.equal (true)
  })

  it ('rejects a second discount on the same travel with 409', async () => {
    const { data: before } = await GET (travel(OPEN_VACATION_2), admin)
    const { status } = await POST (`${travel(OPEN_VACATION_2)}/TravelService.deductDiscount`, { percent: 10 }, reviewer)
    expect (status) .to.equal (409)
    const { data: after } = await GET (travel(OPEN_VACATION_2), admin)
    expect (after.BookingFee) .to.equal (before.BookingFee)
    expect (after.TotalPrice) .to.equal (before.TotalPrice)
  })

  it ('rejects a discount on an Accepted travel with 409', async () => {
    const { status } = await POST (`${travel(ACCEPTED_TRAVEL_2)}/TravelService.deductDiscount`, { percent: 10 }, reviewer)
    expect (status) .to.equal (409)
  })

  it ('rejects a discount on a Canceled travel with 409', async () => {
    const { data: before } = await GET (travel(CANCELED_TRAVEL_2), admin)
    const { status } = await POST (`${travel(CANCELED_TRAVEL_2)}/TravelService.deductDiscount`, { percent: 10 }, reviewer)
    expect (status) .to.equal (409)
    const { data: after } = await GET (travel(CANCELED_TRAVEL_2), admin)
    expect (after.BookingFee) .to.equal (before.BookingFee)
  })

  it ('does not let a client set DiscountApplied directly', async () => {
    const { status } = await POST (`${travel(OPEN_VACATION_3)}/TravelService.draftEdit`, {}, admin)
    expect (status) .to.equal (201)
    const draft = `/processor/Travel(TravelUUID='${OPEN_VACATION_3}',IsActiveEntity=false)`
    expect ((await PATCH (draft, { DiscountApplied: true, Description: 'Business trip to SAP TechEd' }, admin)).status) .to.equal (200)
    const { data } = await GET (draft, admin)
    expect (data) .to.contain ({ DiscountApplied: false, Description: 'Business trip to SAP TechEd' })
    await DELETE (draft, admin)
  })

  it ('keeps the discount single-use across draft editing and activation', async () => {
    const draft = `/processor/Travel(TravelUUID='${OPEN_DRAFT_TRAVEL}',IsActiveEntity=false)`
    expect ((await POST (`${travel(OPEN_DRAFT_TRAVEL)}/TravelService.draftEdit`, {}, admin)).status) .to.equal (201)
    expect ((await POST (`${draft}/TravelService.deductDiscount`, { percent: 10 }, admin)).status) .to.equal (200)
    expect ((await PATCH (draft, { DiscountApplied: false, BeginDate: '2030-06-01', EndDate: '2030-06-14' }, admin)).status) .to.equal (200)
    expect ((await POST (`${draft}/TravelService.deductDiscount`, { percent: 10 }, admin)).status) .to.equal (409)
    expect ((await POST (`${draft}/TravelService.draftActivate`, {}, admin)).status) .to.equal (200)
    const { data } = await GET (travel(OPEN_DRAFT_TRAVEL), admin)
    expect (data) .to.contain ({ BookingFee: 36, DiscountApplied: true })
    expect ((await POST (`${travel(OPEN_DRAFT_TRAVEL)}/TravelService.deductDiscount`, { percent: 10 }, admin)).status) .to.equal (409)
  })

  it ('keeps the discount single-use for a newly created travel', async () => {
    const { data: created } = await POST (`/processor/Travel`, { DiscountApplied: true }, admin)
    const draft = `/processor/Travel(TravelUUID='${created.TravelUUID}',IsActiveEntity=false)`
    await PATCH (draft, { BeginDate: '2030-06-01', EndDate: '2030-06-14', BookingFee: 50, to_Agency_AgencyID: '070048', to_Customer_CustomerID: '000478' }, admin)
    expect ((await POST (`${draft}/TravelService.deductDiscount`, { percent: 10 }, admin)).status) .to.equal (200)
    const activated = await POST (`${draft}/TravelService.draftActivate`, {}, admin)
    expect (activated.status) .to.equal (201)
    expect (activated.data) .to.contain ({ DiscountApplied: true })
    const { data } = await GET (travel(created.TravelUUID), admin)
    expect (data) .to.contain ({ BookingFee: 45, DiscountApplied: true })
    expect ((await POST (`${travel(created.TravelUUID)}/TravelService.deductDiscount`, { percent: 10 }, admin)).status) .to.equal (409)
  })

  it ('does not let a processor reopen a canceled travel through its draft', async () => {
    const draft = `/processor/Travel(TravelUUID='${CANCELED_TRAVEL_2}',IsActiveEntity=false)`
    expect ((await POST (`${travel(CANCELED_TRAVEL_2)}/TravelService.draftEdit`, {}, admin)).status) .to.equal (201)
    expect ((await PATCH (draft, { TravelStatus_code: 'O', Description: 'Reopened flight booking' }, admin)).status) .to.equal (200)
    expect ((await GET (draft, admin)).data) .to.contain ({ TravelStatus_code: 'X', Description: 'Reopened flight booking' })
    expect ((await POST (`${draft}/TravelService.deductDiscount`, { percent: 10 }, admin)).status) .to.equal (409)
    expect ((await POST (`${draft}/TravelService.acceptTravel`, {}, admin)).status) .to.equal (409)
    await DELETE (draft, admin)
  })
})
