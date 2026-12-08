import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { editProfile, getUser } from '../api/users'
import { ME } from '../me'
import { useEffect, useState } from 'react'

export default function ProfilePage() {
  const { data, isPending, error } = useQuery({
    queryKey: ['user', ME],
    queryFn: () => getUser(ME),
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
        userId: ME,
        expectedVersion: data!.version,
        bio: form.bio,
      }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['user', ME] }),
  })

  if (isPending) return <p>Loading...</p>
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
