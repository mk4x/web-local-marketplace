import { useQuery } from '@tanstack/react-query'
import { getCurrentUser } from '../api/auth'
import { getCategories } from '../api/listings'

export const queryKeys = {
  currentUser: ['current-user'] as const,
  categories: ['categories'] as const,
}

export function useCurrentUser() {
  return useQuery({ queryKey: queryKeys.currentUser, queryFn: getCurrentUser })
}

export function useCategories() {
  return useQuery({
    queryKey: queryKeys.categories,
    queryFn: getCategories,
    staleTime: 10 * 60 * 1000,
  })
}
