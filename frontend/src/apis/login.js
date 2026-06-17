import request from '@/utils/http'

export const login = ({username, password}) => {
  return request({
    url: '/user/login',
    method: 'POST',
    data: {
      username,
      password
    }
  })
}