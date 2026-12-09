import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { getCurrentUser } from '../api/auth'
import { editProfile, getUser } from '../api/users'

function ProfileSkeleton() {
    return (
        <div
            className="mx-auto flex max-w-2xl animate-pulse flex-col gap-4"
            aria-busy="true"
            aria-label="Loading profile"
        >
            <div className="flex items-center justify-between">
                <div className="h-7 w-40 rounded bg-gray-200" />
                <div className="h-32 w-32 rounded bg-gray-200" />
            </div>
            <div className="flex flex-col gap-2">
                <div className="h-5 w-12 rounded bg-gray-200" />
                <div className="h-24 w-full rounded bg-gray-200" />
            </div>
            <div className="h-12 w-20 rounded bg-gray-200" />
        </div>
    )
}

export default function ProfilePage() {
    const { data: currentUser, isPending: isCurrentUserPending } = useQuery({
        queryKey: ['current-user'],
        queryFn: getCurrentUser,
    })
    const userId = currentUser?.id ?? ''
    const { data, isPending, error } = useQuery({
        queryKey: ['user', userId],
        queryFn: () => getUser(userId),
        enabled: Boolean(userId),
    })
    // should not really be able to change anything else or picture
    const queryClient = useQueryClient()

    // should not really be able to change anything else or picture
    const [form, setForm] = useState({ bio: '', avatarUrl: '' })

    // fill the form when the user has loaded
    useEffect(() => {
        if (data) setForm((f) => ({ ...f, bio: data.bio ?? '' }))
    }, [data])

    const save = useMutation({
        mutationFn: () =>
            editProfile({
                userId,
                expectedVersion: data!.version,
                bio: form.bio,
            }),
        onSuccess: () =>
            queryClient.invalidateQueries({ queryKey: ['user', userId] }),
    })

    if (isCurrentUserPending) return <ProfileSkeleton />
    if (!currentUser) {
        return (
            <p>
                Please{' '}
                <a href="/auth/login" className="text-blue-600">
                    log in with Google
                </a>{' '}
                to view your profile.
            </p>
        )
    }
    if (isPending) return <ProfileSkeleton />
    if (error) return <p>{error.message}</p>
    if (!data) return <p>User not found</p>

    return (
        <div className="mx-auto max-w-2xl flex flex-col gap-4">
            <div className="flex ">
                <h1 className="text-xl">{data.displayName}</h1>
                <img src="default_pfp.jpg" alt="" className="max-w-md"></img>
            </div>
            <form
                onSubmit={(event) => {
                    event.preventDefault()
                    save.mutate()
                }}
            >
                <div className="flex-col flex">
                    <label htmlFor="bio">Bio</label>
                    <textarea
                        id="bio"
                        placeholder="Bio"
                        className="rounded border border-gray-300 px-3 py-2 w-xl"
                        value={form.bio}
                        onChange={(event) => setForm({ ...form, bio: event.target.value })}
                    />
                </div>

                <button
                    type="submit"
                    disabled={save.isPending}
                    className="rounded bg-green-500 p-3 my-3 cursor-pointer"
                >
                    {save.isPending ? 'Saving...' : 'Save'}
                </button>
            </form>
        </div>
    )
}

/*
for when there is avatarurl or  whatever we decide to use
<input
  type="text"
  placeholder="Avatar URL"
  className={inputClass}
  value={form.avatarUrl}
  onChange={(event) => setForm({ ...form, avatarUrl: event.target.value })}
/>
*/
