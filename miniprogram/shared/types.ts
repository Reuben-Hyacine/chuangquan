export type Id = string | number
export type Persona = 'resident' | 'fresh' | 'volunteer'
export type Category = 'ENVIRONMENT' | 'PARKING' | 'SAFETY' | 'OTHER'
export type CheckType = 'IN' | 'OUT'

export interface Me {
  id: Id
  displayName: string
  role: 'RESIDENT' | 'VOLUNTEER'
  phoneBound: boolean
  phoneBindingMode: 'LOCAL' | 'DEMO' | 'WECHAT'
}

export interface Volunteer {
  id: Id
  realName: string
  community: string
  relation: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED'
  volunteerNo?: string
  result?: string
  idCardMasked?: string
  birthDate?: string
  gender?: string
  avatarFileId?: string
  verifyStatus?: 'UNVERIFIED' | 'VERIFIED'
  verifyMethod?: 'DEMO' | 'ID_CARD' | 'FACE'
  verifiedAt?: string
  totalMinutes: number
  activityCount: number
  totalPoints: number
}

export interface VolunteerMembers {
  members: Volunteer[]
  activeId?: Id
  limit: number
}

export interface Activity {
  id: Id
  title: string
  type: Category
  description: string
  startAt: string
  endAt: string
  address: string
  lat: number
  lng: number
  radiusM: number
  quota: number
  enrolledCount: number
  status: 'DRAFT' | 'PUBLISHED' | 'CLOSED'
  enrolled: boolean
  checkedIn: boolean
  checkedOut: boolean
}

export interface Report {
  id: Id
  type: Category
  description: string
  fileIds: string[]
  lat: number
  lng: number
  address: string
  status: 'SUBMITTED' | 'ACCEPTED' | 'REJECTED' | 'DONE'
  result?: string
  createdAt: string
}

export interface CheckIns {
  totalMinutes: number
  records: { id: Id; activityId: Id; activityTitle: string; type: CheckType; checkedAt: string; minutes?: number }[]
}

export interface PointAccount {
  balance: number
  available: number
  records: { id: Id; points: number; rule: string; createdAt: string }[]
}

export interface Reward {
  id: Id
  name: string
  type: 'PHYSICAL' | 'CERTIFICATE' | 'SERVICE'
  description: string
  points: number
  stock: number
  availableStock?: number
  perUserLimit: number
  validUntil?: string
  status: string
}

export interface RedeemOrder {
  id: Id
  rewardName: string
  points: number
  redeemCode: string
  status: 'PENDING' | 'VERIFIED' | 'CANCELLED'
  createdAt: string
}

export interface Publication {
  id: Id
  title: string
  content: string
  publishAt: string
  coverFileId?: string
}

export interface Coordinates {
  lat: number
  lng: number
  accuracy: number
}
