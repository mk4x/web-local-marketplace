export type ListingValidationInput = {
  title: string
  kind: string
  price: string
  quantity: string
  delivery: string[]
}

export type ListingFieldErrors = {
  title?: string
  price?: string
  quantity?: string
  delivery?: string
}

export function validateListingFields(
  form: ListingValidationInput,
  minTitleLength = 1,
): ListingFieldErrors {
  const errors: ListingFieldErrors = {}
  if (form.title.trim().length < minTitleLength) {
    errors.title =
      minTitleLength > 1
        ? `Title must be at least ${minTitleLength} characters.`
        : 'Title is required.'
  }
  if (form.kind === 'wanted' && !form.price.trim()) {
    errors.price = 'Maximum price is required for wanted listings.'
  } else if (
    form.price &&
    (!Number.isFinite(Number(form.price)) || Number(form.price) < 0)
  ) {
    errors.price = 'Enter a positive number or zero.'
  }
  const quantity = Number(form.quantity)
  if (!Number.isInteger(quantity) || quantity < 1) {
    errors.quantity = 'Quantity must be a whole number of at least 1.'
  }
  if (form.delivery.length === 0) {
    errors.delivery = 'Choose at least one delivery option.'
  }
  return errors
}
